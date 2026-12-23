package com.shoplite.order.payment;

import java.math.BigDecimal;

public interface PaymentGateway {
    String charge(String orderId, BigDecimal amount) throws PaymentDeclinedException;
}
