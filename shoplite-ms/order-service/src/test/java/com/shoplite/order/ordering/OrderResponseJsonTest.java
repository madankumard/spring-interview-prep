package com.shoplite.order.ordering;

import com.shoplite.order.common.Address;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.boot.test.json.JacksonTester;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@JsonTest
class OrderResponseJsonTest {

    @Autowired
    private JacksonTester<OrderResponse> json;

    @Test
    void writesTheOrderShapeThatClientsReadFromTheApi() throws Exception {
        OrderResponse order = new OrderResponse(42L, "clerk@shoplite.com",
                Instant.parse("2026-12-29T10:15:30Z"), OrderStatus.PAID, PaymentMethod.CARD,
                new Address("1 Main St", "Berlin", "10115", "DE"), new BigDecimal("103.99"),
                List.of(new OrderResponse.Item(7L, 1L, "Laptop Stand", 1,
                                new BigDecimal("49.99"), new BigDecimal("49.99")),
                        new OrderResponse.Item(8L, 3L, "USB-C Hub", 2,
                                new BigDecimal("27.00"), new BigDecimal("54.00"))));

        // strict: every field and value must match (field order ignored); an extra or missing field fails
        assertThat(json.write(order)).isStrictlyEqualToJson("""
                {
                  "id": 42,
                  "customerEmail": "clerk@shoplite.com",
                  "placedAt": "2026-12-29T10:15:30Z",
                  "status": "PAID",
                  "paymentMethod": "CARD",
                  "shippingAddress": { "street": "1 Main St", "city": "Berlin", "postalCode": "10115", "country": "DE" },
                  "total": 103.99,
                  "items": [
                    { "id": 7, "productId": 1, "productName": "Laptop Stand", "quantity": 1, "unitPrice": 49.99, "lineTotal": 49.99 },
                    { "id": 8, "productId": 3, "productName": "USB-C Hub", "quantity": 2, "unitPrice": 27.00, "lineTotal": 54.00 }
                  ]
                }
                """);
    }

    @Test
    void writesThePaymentMethodNameNotTheDatabaseCode() throws Exception {
        OrderResponse order = new OrderResponse(43L, "clerk@shoplite.com",
                Instant.parse("2026-12-29T10:15:30Z"), OrderStatus.PLACED, PaymentMethod.CASH_ON_HAND,
                new Address("1 Main St", "Berlin", "10115", "DE"), new BigDecimal("27.00"), List.of());

        var written = json.write(order);

        assertThat(written).extractingJsonPathStringValue("$.paymentMethod").isEqualTo("CASH_ON_HAND");
        assertThat(written).extractingJsonPathArrayValue("$.items").isEmpty();
    }
}
