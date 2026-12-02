package com.shoplite.order;

import com.shoplite.product.Product;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OrderItemEqualityTest {

    private final Product keyboard = new Product("Keyboard", new BigDecimal("49.99"));

    @Test
    void staysInHashSetAfterIdIsAssigned() {
        OrderItem item = new OrderItem(keyboard, 1);
        Set<OrderItem> items = new HashSet<>();
        items.add(item);

        ReflectionTestUtils.setField(item, "id", 51L); // what Hibernate does at flush

        assertThat(items.contains(item)).isTrue();
        assertThat(items.remove(item)).isTrue();
    }

    @Test
    void newItemsAreNeverEqual() {
        assertThat(new OrderItem(keyboard, 1)).isNotEqualTo(new OrderItem(keyboard, 1));
    }

    @Test
    void sameRowLoadedTwiceIsEqual() {
        OrderItem loadedInFirstTransaction = new OrderItem(keyboard, 1);
        OrderItem loadedInSecondTransaction = new OrderItem(keyboard, 1);
        ReflectionTestUtils.setField(loadedInFirstTransaction, "id", 51L);
        ReflectionTestUtils.setField(loadedInSecondTransaction, "id", 51L);

        assertThat(loadedInFirstTransaction)
                .isEqualTo(loadedInSecondTransaction)
                .hasSameHashCodeAs(loadedInSecondTransaction);
    }
}
