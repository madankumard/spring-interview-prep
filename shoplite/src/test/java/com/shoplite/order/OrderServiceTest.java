package com.shoplite.order;

import com.shoplite.notification.NotificationService;
import com.shoplite.payment.PaymentGateway;
import com.shoplite.product.Product;
import com.shoplite.product.ProductRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.shoplite.payment.PaymentAttemptService;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;

class OrderServiceTest {

    @Test
    void placeOrderSavesChargesAndSendsNotification() throws Exception {
        List<String> sent = new ArrayList<>();
        NotificationService fakeNotifications = (to, msg) -> sent.add(to + ":" + msg);
        PaymentGateway approvingGateway = (reference, amount) -> "TEST charge " + amount;
        OrderRepository orderRepository = mock(OrderRepository.class);
        ProductRepository productRepository = mock(ProductRepository.class);
        Product mouse = new Product("Mouse", new BigDecimal("19.99"));
        mouse.restock(10);
        when(productRepository.findForUpdateById(1L)).thenReturn(Optional.of(mouse));
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        PaymentAttemptService paymentAttempts = mock(PaymentAttemptService.class);
        OrderService service = new OrderService(orderRepository, productRepository,
                fakeNotifications, approvingGateway, paymentAttempts, new SimpleMeterRegistry());

        OrderResponse response = service.placeOrder(new PlaceOrderRequest(
                "bob@shoplite.com",
                new PlaceOrderRequest.ShippingAddress("12 MG Road", "Pune", "411001", "IN"),
                PaymentMethod.CARD,
                List.of(new PlaceOrderRequest.Item(1L, 2))));

        assertThat(response.total()).isEqualByComparingTo("39.98");
        assertThat(response.status()).isEqualTo(OrderStatus.PAID);
        assertThat(response.items()).hasSize(1);
        assertThat(sent).singleElement().asString().startsWith("bob@shoplite.com:Order");
        verify(paymentAttempts).recordApproved(anyString(), any(BigDecimal.class), anyString());
        assertThat(mouse.getStockQuantity()).isEqualTo(8);
    }
}
