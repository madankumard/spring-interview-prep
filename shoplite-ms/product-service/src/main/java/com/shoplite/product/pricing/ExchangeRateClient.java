package com.shoplite.product.pricing;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.math.BigDecimal;

@HttpExchange(accept = MediaType.APPLICATION_JSON_VALUE)
public interface ExchangeRateClient {

    @GetExchange("/latest")
    ExchangeRates latest(@RequestParam String base, @RequestParam String symbols);
}
