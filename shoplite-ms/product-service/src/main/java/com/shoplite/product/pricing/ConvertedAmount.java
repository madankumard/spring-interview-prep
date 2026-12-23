package com.shoplite.product.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ConvertedAmount(BigDecimal amount, String currency, LocalDate rateDate) {
}
