package com.shoplite.inventory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private static final Logger log = LoggerFactory.getLogger(InventoryController.class);

    private static final Map<String, Integer> STOCK = Map.of(
            "SKU-1001", 42,
            "SKU-1002", 0);

    // stock held back for each user; the key is the token's "sub" (the resource owner)
    private static final Map<String, List<Reservation>> RESERVATIONS_BY_USER = Map.of(
            "clerk", List.of(new Reservation("SKU-1001", 2), new Reservation("SKU-1002", 1)));

    public record StockResponse(String sku, int available, String calledBy, List<String> scopes) {
    }

    public record Reservation(String sku, int quantity) {
    }

    public record ReservationsResponse(String owner, String client, List<String> scopes, List<Reservation> reservations) {
    }

    // public catalog data: any token with inventory:read, including a service's own token
    @GetMapping("/{sku}")
    public StockResponse stock(@PathVariable String sku, @AuthenticationPrincipal Jwt jwt) {
        List<String> scopes = jwt.getClaimAsStringList("scope");
        log.info("Stock check for {} by '{}' with scopes {}", sku, jwt.getSubject(), scopes);
        return new StockResponse(sku, STOCK.getOrDefault(sku, 0), jwt.getSubject(), scopes);
    }

    // the resource owner's own data: who it belongs to comes from the token, never from the URL
    @GetMapping("/my-reservations")
    public ReservationsResponse myReservations(@AuthenticationPrincipal Jwt jwt) {
        String owner = jwt.getSubject();
        String client = jwt.getClaimAsString("azp") != null ? jwt.getClaimAsString("azp") : jwt.getAudience().getFirst();
        List<String> scopes = jwt.getClaimAsStringList("scope");
        log.info("Reservations for '{}' requested by client '{}' with scopes {}", owner, client, scopes);
        return new ReservationsResponse(owner, client, scopes, RESERVATIONS_BY_USER.getOrDefault(owner, List.of()));
    }
}
