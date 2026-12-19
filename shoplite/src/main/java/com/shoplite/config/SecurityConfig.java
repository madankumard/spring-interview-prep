package com.shoplite.config;

import com.shoplite.security.ProblemResponseWriter;
import com.shoplite.security.RestAccessDeniedHandler;
import com.shoplite.security.RestAuthenticationEntryPoint;
import com.shoplite.security.protection.RateLimitFilter;
import com.shoplite.security.protection.RateLimitProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

import java.util.Map;

@Configuration
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfig {

    private static final String DEFAULT_ENCODING_ID = "bcrypt";
    private static final int BCRYPT_STRENGTH = 12;

    @Bean
    @Order(1)
    SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(EndpointRequest.to("health", "info")).permitAll()
                        .anyRequest().hasRole("ACTUATOR"))
                .httpBasic(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain tokenSecurityFilterChain(HttpSecurity http,
                                                 RateLimitProperties rateLimits,
                                                 ProblemResponseWriter problemWriter) throws Exception {
        http.securityMatcher("/api/auth/token")
                // the SPA logs in from another origin: answer its preflight before Basic auth runs
                .cors(Customizer.withDefaults())
                // per-IP login limit BEFORE Basic auth: a blocked attempt costs no BCrypt check and no DB query
                .addFilterBefore(new RateLimitFilter("login",rateLimits.login(), problemWriter),
                        BasicAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http,
                                               JwtAuthenticationConverter jwtAuthenticationConverter,
                                               RestAuthenticationEntryPoint authenticationEntryPoint,
                                               RestAccessDeniedHandler accessDeniedHandler,
                                               RateLimitProperties rateLimits,
                                               ProblemResponseWriter problemWriter) throws Exception {
        http.securityMatcher("/api/**")
                // CorsFilter runs before authentication, so a preflight (which carries no token) gets 200, not 401
                .cors(Customizer.withDefaults())
                // per-IP API limit before the JWT is parsed and verified
                .addFilterBefore(new RateLimitFilter("api", rateLimits.api(), problemWriter),
                        BearerTokenAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        // refresh: the refresh token in the body is the credential
                        .requestMatchers(HttpMethod.POST, "/api/auth/refresh").permitAll()
                        // catalog: public reads
                        .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                        // reviews: narrower than the product-write rule below, so it must come first
                        .requestMatchers(HttpMethod.POST, "/api/products/*/reviews").hasAuthority("review:create")
                        // catalog writes: admins only
                        .requestMatchers(HttpMethod.POST, "/api/products/**").hasAuthority("product:write")
                        .requestMatchers(HttpMethod.PUT, "/api/products/**").hasAuthority("product:write")
                        .requestMatchers(HttpMethod.PATCH, "/api/products/**").hasAuthority("product:write")
                        .requestMatchers(HttpMethod.DELETE, "/api/products/**").hasAuthority("product:write")
                        // orders: coarse URL gate; finer rules live on OrderService methods
                        .requestMatchers(HttpMethod.POST, "/api/orders").hasAuthority("order:create")
                        .requestMatchers("/api/orders/**").hasAnyRole("USER", "ADMIN")
                        // everything else (incl. /api/payments/**): logged in; PaymentAttemptService enforces payment:read
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(authenticationEntryPoint))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF OFF: the JWT travels in the Authorization header, which a browser never adds on its own,
                // and there is no session cookie for a forged cross-site request to ride on
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @Order(4)
    SecurityFilterChain adminSecurityFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/admin/**", "/login", "/logout")
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().hasRole("ADMIN"))
                .formLogin(form -> form
                        .defaultSuccessUrl("/admin/session", true)
                        .permitAll())
                .logout(logout -> logout
                        .logoutSuccessUrl("/login?logout")
                        .permitAll())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED));
        // CSRF ON (default): the browser sends the JSESSIONID cookie automatically, even on a request
        // started by another site, so every POST/PUT/PATCH/DELETE must also carry the CSRF token
        return http.build();
    }

    @Bean
    @Order(5)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/error", "/hello", "/favicon.ico").permitAll()
                .anyRequest().denyAll());
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        Map<String, PasswordEncoder> encoders = Map.of(
                "bcrypt", new BCryptPasswordEncoder(BCRYPT_STRENGTH),
                "pbkdf2", Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8());
        return new DelegatingPasswordEncoder(DEFAULT_ENCODING_ID, encoders);
    }
}
