package com.shoplite.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ConvertedAmount(BigDecimal amount, String currency, LocalDate rateDate) {
}
