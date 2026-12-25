package com.shoplite.gateway.ratelimit;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.security.Principal;

@Configuration
public class RateLimitConfig {

    /**
     * One token bucket per caller: the user from the JWT ("sub"), or the client IP for anonymous calls.
     * Referenced from the route config as key-resolver: "#{@clientKeyResolver}".
     */
    @Bean
    KeyResolver clientKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .map(Principal::getName)
                .map(user -> "user:" + user)
                .switchIfEmpty(Mono.fromSupplier(() -> {
                    InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
                    return "ip:" + (remote != null ? remote.getAddress().getHostAddress() : "unknown");
                }));
    }
}
