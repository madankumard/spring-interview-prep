package com.shoplite.config;

import com.shoplite.product.ProductStatsQuery;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

@Component
@Endpoint(id = "shopstats")
public class ShopStatsEndpoint {

    private final Environment environment;
    private final ProductStatsQuery productStatsQuery;
    private final Instant startedAt = Instant.now();

    public ShopStatsEndpoint(Environment environment, ProductStatsQuery productStatsQuery) {
        this.environment = environment;
        this.productStatsQuery = productStatsQuery;
    }

    @ReadOperation
    public Map<String, Object> stats() {
        return Map.of("store", environment.getProperty("shoplite.store.name", "ShopLite"),
                "activeProfiles", Arrays.asList(environment.getActiveProfiles()),
                "uptimeSeconds", Duration.between(startedAt, Instant.now()).toSeconds(),
                "catalog", productStatsQuery.catalogStats());
    }
}
