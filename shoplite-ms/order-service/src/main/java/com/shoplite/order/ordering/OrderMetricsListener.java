package com.shoplite.order.ordering;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderMetricsListener {

    private final Counter ordersPlaced;

    OrderMetricsListener(MeterRegistry meterRegistry) {
        this.ordersPlaced = meterRegistry.counter("shoplite.orders.placed");
    }

    @TransactionalEventListener
    void onOrderPaid(OrderPaidEvent event) {
        ordersPlaced.increment();
    }
}
