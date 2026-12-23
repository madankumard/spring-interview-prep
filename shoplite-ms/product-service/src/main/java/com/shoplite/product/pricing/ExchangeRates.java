package com.shoplite.product.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

public record ExchangeRates(String base, LocalDate date, Map<String, BigDecimal> rates) {
}
