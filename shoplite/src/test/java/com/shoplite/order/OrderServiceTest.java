package com.shoplite.order;

import com.shoplite.payment.PaymentAttemptService;
import com.shoplite.payment.PaymentGateway;
import com.shoplite.product.Product;
import com.shoplite.product.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {

    @Test
    void placeOrderReservesStockChargesAndPublishesOrderPaid() throws Exception {
        List<Object> published = new ArrayList<>();
        ApplicationEventPublisher events = published::add;
        PaymentGateway approvingGateway = (reference, amount) -> "TEST charge " + amount;
        PaymentAttemptService paymentAttempts = mock(PaymentAttemptService.class);
        OrderRepository orderRepository = mock(OrderRepository.class);
        ProductRepository productRepository = mock(ProductRepository.class);
        Product mouse = new Product("Mouse", new BigDecimal("19.99"));
        mouse.restock(10);
        when(productRepository.findForUpdateById(1L)).thenReturn(Optional.of(mouse));
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        OrderService service = new OrderService(orderRepository, productRepository,
                approvingGateway, paymentAttempts, events);

        OrderResponse response = service.placeOrder(new PlaceOrderRequest(
                "bob@shoplite.com",
                new PlaceOrderRequest.ShippingAddress("12 MG Road", "Pune", "411001", "IN"),
                PaymentMethod.CARD,
                List.of(new PlaceOrderRequest.Item(1L, 2))));

        assertThat(response.total()).isEqualByComparingTo("39.98");
        assertThat(response.status()).isEqualTo(OrderStatus.PAID);
        assertThat(mouse.getStockQuantity()).isEqualTo(8);
        verify(paymentAttempts).recordApproved(anyString(), any(BigDecimal.class), anyString());
        assertThat(published).singleElement()
                .isInstanceOfSatisfying(OrderPaidEvent.class, event -> {
                    assertThat(event.customerEmail()).isEqualTo("bob@shoplite.com");
                    assertThat(event.total()).isEqualByComparingTo("39.98");
                });
    }
}
