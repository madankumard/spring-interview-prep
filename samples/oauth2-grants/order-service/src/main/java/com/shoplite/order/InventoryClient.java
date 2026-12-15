package com.shoplite.order;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
public class InventoryClient {

    private final RestClient userInventoryRestClient;
    private final RestClient serviceInventoryRestClient;

    public InventoryClient(@Qualifier("userInventoryRestClient") RestClient userInventoryRestClient,
                           @Qualifier("serviceInventoryRestClient") RestClient serviceInventoryRestClient) {
        this.userInventoryRestClient = userInventoryRestClient;
        this.serviceInventoryRestClient = serviceInventoryRestClient;
    }

    public record StockResponse(String sku, int available, String calledBy, List<String> scopes) {
    }

    public record Reservation(String sku, int quantity) {
    }

    public record ReservationsResponse(String owner, String client, List<String> scopes, List<Reservation> reservations) {
    }

    // flow 1: the user's data, read with the user's token
    public ReservationsResponse myReservations() {
        return userInventoryRestClient.get()
                .uri("/api/inventory/my-reservations")
                .retrieve()
                .body(ReservationsResponse.class);
    }

    // flow 2: catalog data, read with order-service's own token
    public StockResponse stock(String sku) {
        return serviceInventoryRestClient.get()
                .uri("/api/inventory/{sku}", sku)
                .retrieve()
                .body(StockResponse.class);
    }
}
