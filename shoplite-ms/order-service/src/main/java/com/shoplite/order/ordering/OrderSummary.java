package com.shoplite.order.ordering;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderSummary(Long id,
                           Instant placedAt,
                           OrderStatus orderStatus,
                           Long itemCount,
                           BigDecimal total) {
}
