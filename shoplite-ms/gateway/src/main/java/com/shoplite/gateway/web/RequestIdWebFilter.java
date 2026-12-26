package com.shoplite.gateway.web;

import io.micrometer.common.KeyValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request an X-Request-Id that every service puts in its logs (their RequestIdFilter reuses it),
 * and logs one line per request with route, status and time.
 * A WebFilter, not a GlobalFilter: it runs before Spring Security, so 401/403 responses get an id and a log line too.
 * The id is also a tag on the gateway's server span: in Zipkin, request.id=<id> finds the whole trace.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdWebFilter implements WebFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestIdWebFilter.class);
    private static final String HEADER = "X-Request-Id";
    private static final String SPAN_TAG = "request.id";
    // a client may pass its own id (e.g. a frontend correlating calls), but only a short, plain one:
    // anything else would end up verbatim in every service's logs (log injection, huge headers)
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(HEADER);
        String requestId = (incoming != null && VALID_ID.matcher(incoming).matches())
                ? incoming
                : UUID.randomUUID().toString();

        // the server observation is started by WebFlux before any WebFilter runs.
        // High cardinality: a tag on the span only, never on the http.server.requests metric
        ServerRequestObservationContext.findCurrent(exchange.getAttributes())
                .ifPresent(context -> context.addHighCardinalityKeyValue(KeyValue.of(SPAN_TAG, requestId)));

        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> headers.set(HEADER, requestId))
                .build();

        // set at commit time, after the downstream response headers were copied in: replaces the service's
        // own X-Request-Id instead of sending the header twice
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(HEADER, requestId);
            return Mono.empty();
        });

        long start = System.nanoTime();
        return chain.filter(exchange.mutate().request(request).build())
                .doFinally(signal -> {
                    Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
                    log.info("[rid={}] {} {} -> route={} status={} in {} ms",
                            requestId, request.getMethod(), request.getPath(),
                            route != null ? route.getId() : "none",
                            exchange.getResponse().getStatusCode(), (System.nanoTime() - start) / 1_000_000);
                });
    }
}
