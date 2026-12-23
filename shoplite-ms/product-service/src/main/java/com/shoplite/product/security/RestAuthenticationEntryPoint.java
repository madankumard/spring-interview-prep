package com.shoplite.product.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final Logger log = LoggerFactory.getLogger(RestAuthenticationEntryPoint.class);

    private final AuthenticationEntryPoint bearerChallenge = new BearerTokenAuthenticationEntryPoint();
    private final ProblemResponseWriter problemWriter;

    public RestAuthenticationEntryPoint(ProblemResponseWriter problemWriter) {
        this.problemWriter = problemWriter;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        log.debug("401 for {} {}: {}", request.getMethod(), request.getRequestURI(), authException.getMessage());

        // sets 401 + WWW-Authenticate: Bearer [error="invalid_token", error_description="..."]
        try {
            bearerChallenge.commence(request, response, authException);
        } catch (jakarta.servlet.ServletException ex) {
            throw new IOException(ex);
        }

        String detail = authException instanceof OAuth2AuthenticationException
                ? "The access token is invalid or has expired."
                : "Authentication is required to access this resource.";
        problemWriter.write(request, response, HttpStatus.UNAUTHORIZED, "unauthorized", detail);
    }
}
