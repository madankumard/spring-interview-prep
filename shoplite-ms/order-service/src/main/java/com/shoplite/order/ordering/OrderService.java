package com.shoplite.order.ordering;

import com.shoplite.order.catalog.ReservedProduct;
import com.shoplite.order.outbox.OutboxEvent;
import com.shoplite.order.outbox.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.*;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public OrderService(OrderRepository orderRepository, OutboxEventRepository outboxEventRepository, ApplicationEventPublisher events, Clock clock) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.events = events;
        this.clock = clock;
    }

    /** Saga step 2: stores the order as PLACED, with the name + price snapshot product-service returned. */
    @Transactional
    public Order createPlacedOrder(PlaceOrderRequest request, UUID reservationId, List<ReservedProduct> reserved) {
        Map<Long, ReservedProduct> byProductId = reserved.stream()
                .collect(Collectors.toMap(ReservedProduct::productId, Function.identity()));

        Order order = new Order(request.customerEmail(),
                request.shippingAddress().toAddress(),
                request.paymentMethod(),
                reservationId);
        request.items().stream()
                .sorted(Comparator.comparing(PlaceOrderRequest.Item::productId))
                .forEach(line -> {
                    ReservedProduct product = byProductId.get(line.productId());
                    order.addItem(new OrderItem(product.productId(), product.name(), product.unitPrice(), line.quantity()));
                });

        Order saved = orderRepository.save(order);
        log.info("Placed order {} with {} items, total {}, reservation {}",
                saved.getId(), saved.getItems().size(), saved.getTotal(), reservationId);
        return saved;
    }

    /** Saga step 3, approved: the notification and metrics listeners run after this commit. */
    @Transactional
    public OrderResponse markPaid(Long orderId) {
        Order order = orderRepository.findWithItemsById(orderId).orElseThrow();
        order.markPaid();
        events.publishEvent(new OrderPaidEvent(order.getId(), order.getCustomerEmail(), order.getTotal()));
        return OrderResponse.from(order);
    }

    /**
     * Saga step 3, declined: the order stays as a CANCELLED record, and the compensation (release the stock)
     * is written to the outbox in the SAME transaction: both commit or neither, so it can't get lost.
     */
    @Transactional
    public void markCancelled(Long orderId) {
        Order order = orderRepository.findById(orderId).orElseThrow();
        order.markCancelled();
        outboxEventRepository.save(OutboxEvent.stockReleaseRequested(order.getId(), order.getReservationId(), clock.instant()));
        log.info("Cancelled order {}: release of reservation {} queued in the outbox", orderId, order.getReservationId());
    }

    public Optional<OrderResponse> findOrder(Long id) {
        return orderRepository.findWithItemsById(id).map(OrderResponse::from);
    }

    public Page<OrderResponse> findRecentOrders(Pageable pageable) {
        return orderRepository.findAll(pageable).map(OrderResponse::from);
    }

    @PreAuthorize("hasRole('ADMIN') or #customerEmail == authentication.name")
    public List<OrderResponse> findOrderHistory(String customerEmail) {
        return orderRepository.findWithItemsByCustomerEmail(customerEmail).stream()
                .map(OrderResponse::from)
                .toList();
    }

    public List<OrderSummary> findOrderSummaries(String customerEmail) {
        return orderRepository.findSummariesByCustomerEmail(customerEmail);
    }

    public OrderFeedResponse findOrderFeed(String customerEmail, String cursor, int size) {
        ScrollPosition position = cursor == null
                ? ScrollPosition.keyset()
                : OrderFeedCursor.decode(cursor).toPosition();

        Window<Order> window = orderRepository.findByCustomerEmailOrderByPlacedAtDescIdDesc(
                customerEmail, position, Limit.of(size));

        String nextCursor = window.hasNext()
                ? OrderFeedCursor.from((KeysetScrollPosition) window.positionAt(window.size() - 1)).encode()
                : null;

        return new OrderFeedResponse(
                window.getContent().stream().map(OrderFeedResponse.Item::from).toList(),
                nextCursor);
    }

    public Optional<OrderDetailsResponse> findOrderDetails(Long id) {
        return orderRepository.findWithItemsById(id)
                .flatMap(order -> orderRepository.findWithNotesById(id))
                .map(OrderDetailsResponse::from);
    }

    @Transactional
    public Optional<OrderDetailsResponse> addNote(Long orderId, AddOrderNoteRequest request) {
        return orderRepository.findById(orderId)
                .map(order -> {
                    order.addNote(new OrderNote(request.text()));
                    orderRepository.flush();
                    log.info("Added note to order {}", orderId);
                    return OrderDetailsResponse.from(order);
                });
    }

    @Transactional
    public Optional<OrderResponse> removeItem(Long orderId, Long itemId) {
        return orderRepository.findById(orderId)
                .flatMap(order -> order.getItems().stream()
                        .filter(item -> item.getId().equals(itemId))
                        .findFirst()
                        .map(item -> {
                            order.removeItem(item);
                            log.info("Removed item {} from order {}", itemId, orderId);
                            return OrderResponse.from(order);
                        }));
    }

    @Transactional
    @Secured("ROLE_ADMIN")
    public boolean deleteOrder(Long id) {
        return orderRepository.findById(id)
                .map(order -> {
                    orderRepository.delete(order);
                    log.info("Deleted order {} with {} items", id, order.getItems().size());
                    return true;
                })
                .orElse(false);
    }
}
