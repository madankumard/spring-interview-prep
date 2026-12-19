package com.shoplite.security.protection;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("shoplite.security.rate-limit")
public record RateLimitProperties(
        Limit login,
        Limit api) {

    public record Limit(
            long capacity,
            Duration period,
            long maxTrackedClients) {
    }
}
