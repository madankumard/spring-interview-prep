package com.shoplite.order;

import com.shoplite.monitoring.LogExecutionTime;
import com.shoplite.notification.NotificationService;
import com.shoplite.payment.PaymentAttemptService;
import com.shoplite.product.Product;
import com.shoplite.product.ProductNotFoundException;
import com.shoplite.product.ProductRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.*;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import com.shoplite.payment.PaymentDeclinedException;
import com.shoplite.payment.PaymentGateway;

@Service
@Transactional(readOnly = true)
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final PaymentGateway paymentGateway;
    private final PaymentAttemptService paymentAttempts;
    private final ApplicationEventPublisher events;

    public OrderService(OrderRepository orderRepository,
                        ProductRepository productRepository,
                        PaymentGateway paymentGateway,
                        PaymentAttemptService paymentAttempts,
                        ApplicationEventPublisher events) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.paymentGateway = paymentGateway;
        this.paymentAttempts = paymentAttempts;
        this.events = events;
    }

    @LogExecutionTime
    @Transactional(rollbackFor = PaymentDeclinedException.class)
    public OrderResponse placeOrder(PlaceOrderRequest request) throws PaymentDeclinedException {
        Order order = new Order(request.customerEmail(),
                request.shippingAddress().toAddress(),
                request.paymentMethod());

        List<PlaceOrderRequest.Item> lines = request.items().stream()
                .sorted(Comparator.comparing(PlaceOrderRequest.Item::productId))
                .toList();

        for (PlaceOrderRequest.Item line : lines) {
            Product product = productRepository.findForUpdateById(line.productId())
                    .orElseThrow(() -> new ProductNotFoundException(line.productId()));
            product.reserveStock(line.quantity());
            order.addItem(new OrderItem(product, line.quantity()));
        }

        Order saved = orderRepository.saveAndFlush(order);
        log.info("Placed order {} with {} items, total {}",
                saved.getId(), saved.getItems().size(), saved.getTotal());

        String reference = "ORD-" + saved.getId();
        String receipt;
        try {
            receipt = paymentGateway.charge(reference, saved.getTotal());
        } catch (PaymentDeclinedException ex) {
            paymentAttempts.recordDeclined(reference, saved.getTotal(), ex.getMessage());
            throw ex;
        }
        paymentAttempts.recordApproved(reference, saved.getTotal(), receipt);
        saved.markPaid();

        log.info("Order {} paid: {}", saved.getId(), receipt);
        events.publishEvent(new OrderPaidEvent(saved.getId(), saved.getCustomerEmail(), saved.getTotal()));
        return OrderResponse.from(saved);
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
