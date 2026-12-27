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
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Orchestrated Saga for placing an order. Each step is a local transaction in ONE service,
 * and no transaction is open while this class waits for product-service or the payment gateway.
 * <ol>
 *   <li>reserve stock in product-service: compensation = release the reservation</li>
 *   <li>save the order as PLACED (order-service)</li>
 *   <li>charge the payment: approved = PAID; declined = CANCELLED + compensation queued in the outbox</li>
 * </ol>
 */
@Service
public class OrderPlacementSaga {

    private static final Logger log = LoggerFactory.getLogger(OrderPlacementSaga.class);

    private final ProductCatalog productCatalog;
    private final OrderService orderService;
    private final PaymentGateway paymentGateway;
    private final PaymentAttemptService paymentAttempts;

    public OrderPlacementSaga(ProductCatalog productCatalog,
                              OrderService orderService,
                              PaymentGateway paymentGateway,
                              PaymentAttemptService paymentAttempts) {
        this.productCatalog = productCatalog;
        this.orderService = orderService;
        this.paymentGateway = paymentGateway;
        this.paymentAttempts = paymentAttempts;
    }

    @LogExecutionTime
    public OrderResponse placeOrder(PlaceOrderRequest request) throws PaymentDeclinedException{
        // the orchestrator picks the id up front: the same UUID names the reservation in both services
        UUID reservationId = UUID.randomUUID();

        // step 1 (product-service transaction): all lines reserved, or a 404/409 and nothing to undo
        List<ReservedProduct> reserved = productCatalog.reserve(reservationId, request.items().stream()
                .map(item -> new StockReservationRequest.Line(item.productId(), item.quantity()))
                .toList());

        // step 2 (order-service transaction): if it fails, step 1 is already committed and must be undone
        // There is no order row to queue an outbox event with, so the release is tried once, directly.
        Order order;
        try{
            order = orderService.createPlacedOrder(request, reservationId, reserved);
        }catch (RuntimeException ex){
            log.warn("Saving the order failed: compensating reservation {}", reservationId);
            releaseStock(reservationId);
            throw ex;
        }

        // step 3: a gateway error other than a decline leaves the order PLACED (outcome unknown: maybe charged)
        String reference = "ORD-" + order.getId();
        String receipt;
        try{
            receipt = paymentGateway.charge(reference, order.getTotal());
        }catch (PaymentDeclinedException ex){
             paymentAttempts.recordDeclined(reference, order.getTotal(), ex.getMessage());
            // CANCELLED + outbox row in one transaction; OutboxRelay sends the release and retries until it works
             orderService.markCancelled(order.getId());
            log.warn("Order {} payment declined: order cancelled, stock release queued in the outbox", order.getId());
            throw ex;
        }
        paymentAttempts.recordApproved(reference, order.getTotal(), receipt);
        OrderResponse paid = orderService.markPaid(order.getId());
        log.info("Order {} paid: {}", order.getId(), receipt);
        return paid;
    }

    private void releaseStock(UUID reservationId){
        try {
            productCatalog.release(reservationId);
        }catch (RuntimeException ex){
            // only for a failed step 2: nothing retries this one, so the stock stays reserved until fixed by hand
            log.error("Compensation FAILED: stock reservation {} is still held in product-service: {}",
                    reservationId, ex.getMessage());
        }
    }
}