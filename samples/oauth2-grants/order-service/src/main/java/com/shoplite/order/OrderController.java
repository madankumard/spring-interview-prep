package com.shoplite.order;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

@RestController
public class OrderController {

    private final InventoryClient inventoryClient;

    public OrderController(InventoryClient inventoryClient) {
        this.inventoryClient = inventoryClient;
    }

    public record MeResponse(String user,
                             Map<String, Object> idTokenClaims,
                             Set<String> accessTokenScopes,
                             Instant accessTokenExpiresAt) {
    }

    // flow 1: who logged in, and what the user's tokens contain
    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal OidcUser user,
                         @RegisteredOAuth2AuthorizedClient("shoplite") OAuth2AuthorizedClient userClient) {
        return new MeResponse(
                user.getName(),
                user.getIdToken().getClaims(),
                userClient.getAccessToken().getScopes(),
                userClient.getAccessToken().getExpiresAt());
    }

    // flow 1: order-service reads the USER's data from inventory-service with the user's access token
    @GetMapping("/api/orders/my-reservations")
    public InventoryClient.ReservationsResponse myReservations() {
        return inventoryClient.myReservations();
    }

    // flow 2: order-service calls inventory-service as itself, not as the user
    @GetMapping("/api/orders/stock/{sku}")
    public InventoryClient.StockResponse checkStock(@PathVariable String sku) {
        return inventoryClient.stock(sku);
    }
}
