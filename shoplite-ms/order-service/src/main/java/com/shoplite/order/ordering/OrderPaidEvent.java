package com.shoplite.order.ordering;

import java.math.BigDecimal;

public record OrderPaidEvent(Long orderId, String customerEmail, BigDecimal total) {
}
