package com.shoplite.order.ordering;

import com.shoplite.order.catalog.ProductCatalog;
import com.shoplite.order.catalog.ReservedProduct;
import com.shoplite.order.catalog.StockReservationRequest;
import com.shoplite.order.monitoring.LogExecutionTime;
import com.shoplite.order.payment.PaymentAttemptService;
import com.shoplite.order.payment.PaymentDeclinedException;
import com.shoplite.order.payment.PaymentGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.*;
import org.springframework.security.access.annotation.Secured;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final ProductCatalog productCatalog;
    private final PaymentGateway paymentGateway;
    private final PaymentAttemptService paymentAttempts;
    private final ApplicationEventPublisher events;

    public OrderService(OrderRepository orderRepository,
                        ProductCatalog productCatalog,
                        PaymentGateway paymentGateway,
                        PaymentAttemptService paymentAttempts,
                        ApplicationEventPublisher events) {
        this.orderRepository = orderRepository;
        this.productCatalog = productCatalog;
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

        // remote call to product-service: checks and decrements stock for ALL lines in its own transaction,
        // and returns the name + price snapshot we store on each item
        Map<Long, ReservedProduct> reserved = productCatalog.reserve(lines.stream()
                        .map(line -> new StockReservationRequest.Line(line.productId(), line.quantity()))
                        .toList())
                .stream()
                .collect(Collectors.toMap(ReservedProduct::productId, Function.identity()));

        for (PlaceOrderRequest.Item line : lines) {
            ReservedProduct product = reserved.get(line.productId());
            order.addItem(new OrderItem(product.productId(), product.name(), product.unitPrice(), line.quantity()));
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
            // KNOWN GAP (M3, on purpose): this rollback is local only. The stock reserved in product-service
            // stays reserved: there is no transaction spanning two databases (MS 5). M10 fixes it with a Saga.
            log.warn("Order {} payment declined: stock reserved in product-service is NOT released", saved.getId());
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
