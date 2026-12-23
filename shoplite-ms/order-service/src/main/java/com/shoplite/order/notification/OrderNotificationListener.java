package com.shoplite.order.notification;

import com.shoplite.order.ordering.OrderPaidEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(OrderNotificationListener.class);

    private final NotificationService notificationService;

    public OrderNotificationListener(@Qualifier("emailNotificationService") NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Async
    @TransactionalEventListener
    public void onOrderPaid(OrderPaidEvent event) {
        log.info("Sending notification for order {} on thread {} (virtual={}) as user {}",
                event.orderId(), Thread.currentThread(), Thread.currentThread().isVirtual(), currentUser());
        notificationService.send(event.customerEmail(),
                "Order " + event.orderId() + " paid, total " + event.total());
    }

    public String currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null ? authentication.getName() : "<none>";
    }
}
