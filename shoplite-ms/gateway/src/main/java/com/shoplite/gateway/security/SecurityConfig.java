package com.shoplite.gateway.security;

import org.springframework.boot.security.autoconfigure.actuate.web.reactive.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;

/**
 * Edge check only: is there a valid token at all? Fine-grained rules (order:create, product:write, ...)
 * stay in each service, which validates the same token again (the Authorization header is forwarded as is).
 * Same three chains as the services (actuator, api, deny the rest), in their WebFlux form.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    @Order(1)
    SecurityWebFilterChain actuatorSecurityFilterChain(ServerHttpSecurity http,
                                                       RestAuthenticationEntryPoint authenticationEntryPoint,
                                                       RestAccessDeniedHandler accessDeniedHandler) {
        // /actuator/gateway/** (routes, refresh) is a controller-style endpoint that EndpointRequest doesn't match
        http.securityMatcher(ServerWebExchangeMatchers.matchers(
                        EndpointRequest.toAnyEndpoint(),
                        ServerWebExchangeMatchers.pathMatchers("/actuator/gateway/**")))
                .authorizeExchange(exchange -> exchange
                        .matchers(EndpointRequest.to("health", "info")).permitAll()
                        .anyExchange().hasRole("ACTUATOR"))
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        return stateless(http, authenticationEntryPoint, accessDeniedHandler).build();
    }

    @Bean
    @Order(2)
    SecurityWebFilterChain apiSecurityFilterChain(ServerHttpSecurity http,
                                                  RestAuthenticationEntryPoint authenticationEntryPoint,
                                                  RestAccessDeniedHandler accessDeniedHandler) {
        http.securityMatcher(ServerWebExchangeMatchers.pathMatchers("/api/**"))
                .authorizeExchange(exchange -> exchange
                        // login (Basic, checked by auth-service), refresh (refresh token in the body)
                        .pathMatchers(HttpMethod.POST, "/api/auth/token", "/api/auth/refresh").permitAll()
                        // public catalog reads (incl. /api/products/*/sales, served by order-service)
                        .pathMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                        // everything else: a valid token; the service behind decides what this user may do
                        .anyExchange().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        return stateless(http, authenticationEntryPoint, accessDeniedHandler).build();
    }

    @Bean
    @Order(3)
    SecurityWebFilterChain defaultSecurityFilterChain(ServerHttpSecurity http,
                                                      RestAuthenticationEntryPoint authenticationEntryPoint,
                                                      RestAccessDeniedHandler accessDeniedHandler) {
        // no route for anything else: refuse at the edge
        http.authorizeExchange(exchange -> exchange
                .pathMatchers("/favicon.ico").permitAll()
                .anyExchange().denyAll());
        return stateless(http, authenticationEntryPoint, accessDeniedHandler).build();
    }

    /**
     * WebFlux has no sessionManagement(STATELESS). The same effect takes two settings:
     * never store the SecurityContext (no WebSession), and never save the request for a "redirect after login".
     */
    private static ServerHttpSecurity stateless(ServerHttpSecurity http,
                                                RestAuthenticationEntryPoint authenticationEntryPoint,
                                                RestAccessDeniedHandler accessDeniedHandler) {
        return http
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)   // Basic on /api/auth/token is for auth-service
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)         // logout is POST /api/auth/logout in auth-service
                // CSRF OFF: the JWT travels in the Authorization header, and there is no session cookie
                .csrf(ServerHttpSecurity.CsrfSpec::disable);
    }
}
