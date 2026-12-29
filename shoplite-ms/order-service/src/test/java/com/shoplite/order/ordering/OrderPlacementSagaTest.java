package com.shoplite.order.ordering;

import com.shoplite.order.catalog.ProductCatalog;
import com.shoplite.order.catalog.ProductCatalogUnavailableException;
import com.shoplite.order.catalog.ProductReservationRejectedException;
import com.shoplite.order.catalog.ReservedProduct;
import com.shoplite.order.catalog.StockReservationRequest;
import com.shoplite.order.common.Address;
import com.shoplite.order.payment.FakePaymentGateway;
import com.shoplite.order.payment.PaymentAttemptService;
import com.shoplite.order.payment.PaymentDeclinedException;
import com.shoplite.order.payment.PaymentGateway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderPlacementSagaTest {

    private static final Long ORDER_ID = 42L;
    private static final Address ADDRESS = new Address("1 Main St", "Berlin", "10115", "DE");

    @Mock
    private ProductCatalog productCatalog;

    @Mock
    private OrderService orderService;

    @Mock
    private PaymentAttemptService paymentAttempts;

    // a spy wraps a REAL object: charge() runs the real sandbox rule (decline above 300.00), and calls can be verified
    @Spy
    private PaymentGateway paymentGateway = new FakePaymentGateway(new BigDecimal("300.00"));

    // a mocked entity: only the two getters the saga reads
    @Mock
    private Order order;

    @InjectMocks
    private OrderPlacementSaga saga;

    @Captor
    private ArgumentCaptor<UUID> reservationId;

    @Captor
    private ArgumentCaptor<List<StockReservationRequest.Line>> lines;

    private final PlaceOrderRequest request = new PlaceOrderRequest("clerk@shoplite.com",
            new PlaceOrderRequest.ShippingAddress("1 Main St", "Berlin", "10115", "DE"),
            PaymentMethod.CARD,
            List.of(new PlaceOrderRequest.Item(1L, 1), new PlaceOrderRequest.Item(3L, 2)));

    private final List<ReservedProduct> reserved = List.of(
            new ReservedProduct(1L, "Wireless Mouse", new BigDecimal("24.99")),
            new ReservedProduct(3L, "USB-C Hub", new BigDecimal("39.50")));

    @Test
    void paidOrderRunsAllThreeStepsInOrder() throws PaymentDeclinedException {
        when(productCatalog.reserve(any(), any())).thenReturn(reserved);
        when(orderService.createPlacedOrder(eq(request), any(), eq(reserved))).thenReturn(order);
        orderTotals("103.99");
        OrderResponse paid = paidResponse("103.99");
        when(orderService.markPaid(ORDER_ID)).thenReturn(paid);

        OrderResponse result = saga.placeOrder(request);

        assertThat(result).isSameAs(paid);

        // the captor records what the saga passed in: the request items became reservation lines
        verify(productCatalog).reserve(reservationId.capture(), lines.capture());
        assertThat(lines.getValue()).containsExactly(
                new StockReservationRequest.Line(1L, 1),
                new StockReservationRequest.Line(3L, 2));

        // the SAME reservation id is stored on the order
        verify(orderService).createPlacedOrder(request, reservationId.getValue(), reserved);
        verify(paymentAttempts).recordApproved(eq("ORD-42"), eq(new BigDecimal("103.99")), startsWith("FAKE charge"));

        InOrder steps = inOrder(productCatalog, orderService, paymentGateway);
        steps.verify(productCatalog).reserve(any(), any());
        steps.verify(orderService).createPlacedOrder(any(), any(), any());
        steps.verify(paymentGateway).charge("ORD-42", new BigDecimal("103.99"));
        steps.verify(orderService).markPaid(ORDER_ID);

        verify(productCatalog, never()).release(any());
    }

    @Test
    void declinedPaymentCancelsTheOrderAndLeavesTheReleaseToTheOutbox() {
        when(productCatalog.reserve(any(), any())).thenReturn(reserved);
        when(orderService.createPlacedOrder(any(), any(), any())).thenReturn(order);
        orderTotals("498.00");   // above the spy's real 300.00 limit

        assertThatThrownBy(() -> saga.placeOrder(request))
                .isInstanceOf(PaymentDeclinedException.class);

        verify(paymentAttempts).recordDeclined(eq("ORD-42"), eq(new BigDecimal("498.00")), anyString());
        verify(orderService).markCancelled(ORDER_ID);   // void method: verify is the only way to check it
        verify(orderService, never()).markPaid(any());
        verify(productCatalog, never()).release(any());   // markCancelled queued it in the outbox
    }

    @Test
    void failedOrderSaveReleasesTheReservationDirectly() {
        when(productCatalog.reserve(any(), any())).thenReturn(reserved);
        DataIntegrityViolationException saveFailed = new DataIntegrityViolationException("orders insert failed");
        when(orderService.createPlacedOrder(any(), any(), any())).thenThrow(saveFailed);

        assertThatThrownBy(() -> saga.placeOrder(request)).isSameAs(saveFailed);

        verify(productCatalog).reserve(reservationId.capture(), any());
        verify(productCatalog).release(reservationId.getValue());   // compensation for exactly that reservation
        verifyNoInteractions(paymentGateway, paymentAttempts);
    }

    @Test
    void failedCompensationDoesNotHideTheOriginalError() {
        when(productCatalog.reserve(any(), any())).thenReturn(reserved);
        DataIntegrityViolationException saveFailed = new DataIntegrityViolationException("orders insert failed");
        when(orderService.createPlacedOrder(any(), any(), any())).thenThrow(saveFailed);
        // release() returns void, so when(...).thenThrow(...) can't be used: doThrow(...).when(mock).method(...)
        doThrow(new ProductCatalogUnavailableException(new RuntimeException("product-service down")))
                .when(productCatalog).release(any());

        assertThatThrownBy(() -> saga.placeOrder(request)).isSameAs(saveFailed);

        verify(productCatalog).release(any());
    }

    @Test
    void rejectedReservationStopsBeforeAnythingIsSaved() {
        ProblemDetail outOfStock = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Product 3 has only 1 in stock");
        when(productCatalog.reserve(any(), any()))
                .thenThrow(new ProductReservationRejectedException(HttpStatus.CONFLICT, outOfStock));

        assertThatThrownBy(() -> saga.placeOrder(request))
                .isInstanceOf(ProductReservationRejectedException.class)
                .hasMessage("Product 3 has only 1 in stock");

        verifyNoInteractions(orderService, paymentGateway, paymentAttempts);
        verify(productCatalog, never()).release(any());
    }

    private void orderTotals(String total) {
        when(order.getId()).thenReturn(ORDER_ID);
        when(order.getTotal()).thenReturn(new BigDecimal(total));
    }

    private OrderResponse paidResponse(String total) {
        return new OrderResponse(ORDER_ID, "clerk@shoplite.com", Instant.parse("2026-12-28T10:00:00Z"),
                OrderStatus.PAID, PaymentMethod.CARD, ADDRESS, new BigDecimal(total), List.of());
    }
}
