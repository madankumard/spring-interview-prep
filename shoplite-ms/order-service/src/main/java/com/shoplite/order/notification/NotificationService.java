package com.shoplite.order.notification;

public interface NotificationService {
    void send(String to, String message);
}
