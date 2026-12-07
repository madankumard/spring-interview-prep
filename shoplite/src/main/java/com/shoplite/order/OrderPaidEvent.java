package com.shoplite.order;

import java.math.BigDecimal;

public record OrderPaidEvent(Long orderId, String customerEmail, BigDecimal total) {
}
