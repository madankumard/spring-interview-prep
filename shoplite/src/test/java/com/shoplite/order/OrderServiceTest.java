package com.shoplite.order;

import com.shoplite.notification.NotificationService;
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

class OrderServiceTest {

    @Test
    void placeOrderSavesOrderAndSendsNotification() {
        List<String> sent = new ArrayList<>();
        NotificationService fake = (to, msg) -> sent.add(to + ":" + msg);
        OrderRepository orderRepository = mock(OrderRepository.class);
        ProductRepository productRepository = mock(ProductRepository.class);
        when(productRepository.findById(1L))
                .thenReturn(Optional.of(new Product("Mouse", new BigDecimal("19.99"))));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        OrderService service = new OrderService(orderRepository, productRepository, fake, new SimpleMeterRegistry());

        OrderResponse response = service.placeOrder(new PlaceOrderRequest(
                "bob@shoplite.com",
                new PlaceOrderRequest.ShippingAddress("12 MG Road", "Pune", "411001", "IN"),
                PaymentMethod.CARD,
                List.of(new PlaceOrderRequest.Item(1L, 2))));

        assertThat(response.total()).isEqualByComparingTo("39.98");
        assertThat(response.items()).hasSize(1);
        assertThat(sent).singleElement().asString().startsWith("bob@shoplite.com:Order");
    }
}
