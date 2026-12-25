package com.shoplite.gateway.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 401 with WWW-Authenticate: Bearer [error="invalid_token", ...] plus a problem+json body.
 * Builds the header itself: the reactive BearerTokenServerAuthenticationEntryPoint completes the response,
 * so no body could be written after it.
 */
@Component
public class RestAuthenticationEntryPoint implements ServerAuthenticationEntryPoint {

    private static final Logger log = LoggerFactory.getLogger(RestAuthenticationEntryPoint.class);

    private final ProblemResponseWriter problemWriter;

    public RestAuthenticationEntryPoint(ProblemResponseWriter problemWriter) {
        this.problemWriter = problemWriter;
    }

    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException authException) {
        log.debug("401 for {} {}: {}", exchange.getRequest().getMethod(), exchange.getRequest().getPath(),
                authException.getMessage());

        String challenge = "Bearer";
        String detail = "Authentication is required to access this resource.";
        if (authException instanceof OAuth2AuthenticationException oauth2Exception) {
            OAuth2Error error = oauth2Exception.getError();
            challenge = "Bearer error=\"" + error.getErrorCode() + "\""
                    + (error.getDescription() != null ? ", error_description=\"" + error.getDescription() + "\"" : "");
            detail = "The access token is invalid or has expired.";
        }
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, challenge);
        return problemWriter.write(exchange, HttpStatus.UNAUTHORIZED, "unauthorized", detail);
    }
}
