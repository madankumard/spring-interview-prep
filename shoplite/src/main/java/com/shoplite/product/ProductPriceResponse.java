package com.shoplite.product;

import com.shoplite.pricing.ConvertedAmount;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProductPriceResponse(Long productId, BigDecimal amount, String currency, LocalDate rateDate) {

    public static ProductPriceResponse of(Long productId, ConvertedAmount converted) {
        return new ProductPriceResponse(productId, converted.amount(),
                converted.currency(), converted.rateDate());
    }
}
