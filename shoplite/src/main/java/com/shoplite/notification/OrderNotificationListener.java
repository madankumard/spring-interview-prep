package com.shoplite.notification;

import com.shoplite.order.OrderPaidEvent;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderNotificationListener {

    private final NotificationService notificationService;

    public OrderNotificationListener(@Qualifier("emailNotificationService") NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Async
    @TransactionalEventListener
    public void onOrderPaid(OrderPaidEvent event) {
        notificationService.send(event.customerEmail(),
                "Order " + event.orderId() + " paid, total " + event.total());
    }
}
