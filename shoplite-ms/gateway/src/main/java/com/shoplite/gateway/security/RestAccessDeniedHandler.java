package com.shoplite.gateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.security.Principal;

@Component
public class RestAccessDeniedHandler implements ServerAccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(RestAccessDeniedHandler.class);

    private final ProblemResponseWriter problemWriter;

    public RestAccessDeniedHandler(ProblemResponseWriter problemWriter) {
        this.problemWriter = problemWriter;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, AccessDeniedException denied) {
        return exchange.getPrincipal()
                .map(Principal::getName)
                .defaultIfEmpty("unknown")
                .doOnNext(username -> log.warn("403 for user '{}' on {} {}", username,
                        exchange.getRequest().getMethod(), exchange.getRequest().getPath()))
                .then(Mono.defer(() -> problemWriter.write(exchange, HttpStatus.FORBIDDEN, "forbidden",
                        "You do not have permission to perform this action.")));
    }
}
