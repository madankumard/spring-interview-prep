package com.shoplite.product.pricing;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.registry.ImportHttpServices;

@Configuration
@ImportHttpServices(group = "exchange-rates", types = ExchangeRateClient.class)
public class ExchangeRateClientConfig {
}
