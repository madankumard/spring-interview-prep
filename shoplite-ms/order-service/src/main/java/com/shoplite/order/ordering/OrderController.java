package com.shoplite.order.ordering;

import com.shoplite.order.payment.PaymentDeclinedException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderPlacementSaga orderPlacement;

    public OrderController(OrderService orderService, OrderPlacementSaga orderPlacement) {
        this.orderService = orderService;
        this.orderPlacement = orderPlacement;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OrderResponse> place(@Valid @RequestBody PlaceOrderRequest request)
            throws PaymentDeclinedException {
        OrderResponse order = orderPlacement.placeOrder(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(order.id())
                .toUri();
        return ResponseEntity.created(location).body(order);
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderResponse> get(@PathVariable Long id) {
        return orderService.findOrder(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping(params = "customerEmail")
    public List<OrderResponse> history(@RequestParam String customerEmail) {
        return orderService.findOrderHistory(customerEmail);
    }

    @GetMapping("/summaries")
    public List<OrderSummary> summaries(@RequestParam String customerEmail) {
        return orderService.findOrderSummaries(customerEmail);
    }

    @GetMapping("/feed")
    public OrderFeedResponse feed(@RequestParam String customerEmail,
                                  @RequestParam(required = false) String cursor,
                                  @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return orderService.findOrderFeed(customerEmail, cursor, size);
    }

    @GetMapping
    public PagedModel<OrderResponse> recent(@PageableDefault(size = 20, sort = "placedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(orderService.findRecentOrders(pageable));
    }

    @GetMapping("/{id}/details")
    public ResponseEntity<OrderDetailsResponse> details(@PathVariable Long id) {
        return orderService.findOrderDetails(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping(path = "/{id}/notes", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OrderDetailsResponse> addNote(@PathVariable Long id,
                                                        @Valid @RequestBody AddOrderNoteRequest request) {
        return orderService.addNote(id, request)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{orderId}/items/{itemId}")
    public ResponseEntity<OrderResponse> removeItem(@PathVariable Long orderId, @PathVariable Long itemId) {
        return orderService.removeItem(orderId, itemId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        return orderService.deleteOrder(id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }
}
