package com.shoplite.security.protection;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("shoplite.security.login-protection")
public record LoginProtectionProperties(
        int maxFailedAttempts,
        Duration lockDuration) {
}
