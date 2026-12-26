package com.shoplite.auth.security;

import com.shoplite.auth.protection.RateLimitFilter;
import com.shoplite.auth.protection.RateLimitProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

import java.util.Map;

/**
 * Issues tokens (login with HTTP Basic, refresh) and is also a resource server for its own API.
 * Unlike the other services it validates tokens with its local public key: JwtConfig's JwtDecoder and
 * JwtAuthenticationConverter beans, which .jwt(Customizer.withDefaults()) picks up.
 * Same actuator / api / deny-the-rest chains and problem+json 401/403 bodies as the other services.
 */
@Configuration
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfig {

    private static final String DEFAULT_ENCODING_ID = "bcrypt";
    private static final int BCRYPT_STRENGTH = 12;

    @Bean
    @Order(1)
    SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http,
                                                    RestAuthenticationEntryPoint authenticationEntryPoint,
                                                    RestAccessDeniedHandler accessDeniedHandler,
                                                    ProblemResponseWriter problemWriter) throws Exception {
        http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(EndpointRequest.to("health", "info")).permitAll()
                        .anyRequest().hasRole("ACTUATOR"))
                // same as the other services: a JWT with ROLE_ACTUATOR; Basic still works here because the users live here
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(authenticationEntryPoint))
                .httpBasic(basic -> basic.authenticationEntryPoint(basicChallenge(problemWriter)))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain tokenSecurityFilterChain(HttpSecurity http,
                                                 RateLimitProperties rateLimits,
                                                 ProblemResponseWriter problemWriter,
                                                 RestAccessDeniedHandler accessDeniedHandler) throws Exception {
        AuthenticationEntryPoint basicChallenge = basicChallenge(problemWriter);
        http.securityMatcher("/api/auth/token")
                // per-IP login limit BEFORE Basic auth: a blocked attempt costs no BCrypt check and no DB query
                .addFilterBefore(new RateLimitFilter("login", rateLimits.login(), problemWriter),
                        BasicAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().authenticated())
                // wrong password (sent by the filter) and no credentials at all (sent by exception handling): same 401
                .httpBasic(basic -> basic.authenticationEntryPoint(basicChallenge))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(basicChallenge)
                        .accessDeniedHandler(accessDeniedHandler))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain jwksSecurityFilterChain(HttpSecurity http) throws Exception {
        // public: every resource server fetches the signing key from here, before it can validate anything
        http.securityMatcher("/.well-known/**")
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().permitAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @Order(4)
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http,
                                               RestAuthenticationEntryPoint authenticationEntryPoint,
                                               RestAccessDeniedHandler accessDeniedHandler) throws Exception {
        http.securityMatcher("/api/**")
                .authorizeHttpRequests(auth -> auth
                        // refresh: the refresh token in the body is the credential
                        .requestMatchers(HttpMethod.POST, "/api/auth/refresh").permitAll()
                        // logout, /api/me: a valid access token
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(authenticationEntryPoint))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF OFF: the JWT travels in the Authorization header, and there is no session cookie
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @Order(5)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http,
                                                   RestAuthenticationEntryPoint authenticationEntryPoint,
                                                   RestAccessDeniedHandler accessDeniedHandler) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/error", "/favicon.ico").permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                // STATELESS also means no saved request: a denied call doesn't create a JSESSIONID
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        Map<String, PasswordEncoder> encoders = Map.of(
                "bcrypt", new BCryptPasswordEncoder(BCRYPT_STRENGTH),
                "pbkdf2", Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8());
        return new DelegatingPasswordEncoder(DEFAULT_ENCODING_ID, encoders);
    }

    /**
     * 401 for HTTP Basic: WWW-Authenticate: Basic plus the same problem+json body as every other 401.
     * One message for wrong password, unknown user and locked account, so a caller can't tell which usernames exist.
     */
    private static AuthenticationEntryPoint basicChallenge(ProblemResponseWriter problemWriter) {
        return (request, response, authException) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"shoplite\"");
            problemWriter.write(request, response, HttpStatus.UNAUTHORIZED, "unauthorized",
                    "Invalid username or password.");
        };
    }
}
