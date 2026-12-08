# Spring Security — Notes

## Security 1 — Filter chain — DelegatingFilterProxy → FilterChainProxy → SecurityFilterChain

**Answer:**
- Spring Security is built on **servlet filters**, and they run **before the request reaches the `DispatcherServlet`** and the controllers. If a request isn't authenticated or allowed, it's rejected with 401 or 403 inside the filters, and the controller code never runs.

- There are three layers. The servlet container (Tomcat) only knows its own filters, so Spring registers one filter there, **`DelegatingFilterProxy`**. That filter **delegates** to a Spring bean named `springSecurityFilterChain`, which is the **`FilterChainProxy`**. `FilterChainProxy` then picks the matching **`SecurityFilterChain`** and runs its filters in order.

- A **`SecurityFilterChain`** is what I configure as a `@Bean` with `HttpSecurity`. It's a **request matcher plus an ordered list of security filters**, about 10–15 of them, each with **one job**: load the security context, check CSRF, authenticate with Basic or a JWT, translate exceptions into 401/403, and finally authorize the request.

**Key points:**
- **`DelegatingFilterProxy`, the bridge to Spring**: Tomcat creates and manages its servlet filters itself, so it can't use Spring beans with injected dependencies directly. `DelegatingFilterProxy` is a plain servlet filter registered in Tomcat, and on each request it **looks up the Spring bean** `springSecurityFilterChain` and passes the request to it. In Spring Boot it's **registered automatically**, so you never write it yourself.
```
Tomcat filter chain:  ... → DelegatingFilterProxy → ... → DispatcherServlet → OrderController
                                   │ delegates to the bean "springSecurityFilterChain"
                                   ▼
                            FilterChainProxy → picks a SecurityFilterChain → runs its filters
```

- **`FilterChainProxy`, the single entry point**: it holds **all** `SecurityFilterChain` beans and uses the **first chain whose matcher matches** the request, ignoring the rest. It also does work that must happen for every request. It applies the **`HttpFirewall`**, which rejects suspicious URLs such as ones containing `..` or encoded slashes, and it **clears the `SecurityContext`** after the request, so one user's login never leaks into the next request on the same thread. That's why it's the best place to put a breakpoint when debugging security.

- **`SecurityFilterChain`, your configuration**: in ShopLite it's the `@Bean` in `ActuatorSecurityConfig`. Every `http.xxx(...)` call **adds or configures a filter**: `httpBasic(...)` adds `BasicAuthenticationFilter`, `csrf(...)` configures `CsrfFilter`, and `authorizeHttpRequests(...)` configures `AuthorizationFilter`. Since **Spring Security 6**, this bean **replaces the removed `WebSecurityConfigurerAdapter`**.
```java
@Bean
SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(auth -> auth
                    .requestMatchers(EndpointRequest.toAnyEndpoint()).hasRole("ACTUATOR")
                    .anyRequest().permitAll())
        .httpBasic(Customizer.withDefaults());       // → BasicAuthenticationFilter
    return http.build();
}
```

- **The important filters in their real order**:
  - **`SecurityContextHolderFilter`** loads the `SecurityContext` (who the user is) for the current request, for example from the HTTP session.
  - **`CorsFilter`**, **`CsrfFilter`** and **`LogoutFilter`** handle cross-origin requests, CSRF tokens and logout URLs.
  - **The authentication filters** each read one kind of credentials and store the logged-in user in the context: `UsernamePasswordAuthenticationFilter` for form login, `BasicAuthenticationFilter`, and `BearerTokenAuthenticationFilter` for JWTs.
  - **`AnonymousAuthenticationFilter`** puts an "anonymous" user into the context when nobody logged in, so later code never sees `null`.
  - **`ExceptionTranslationFilter`** catches security exceptions from the filters after it and turns them into **401** (not logged in) or **403** (logged in but not allowed).
  - **`AuthorizationFilter`** is **last**, and it checks the `authorizeHttpRequests` rules for the URL.

- **Adding your own filter**: you insert it at a fixed position with `addFilterBefore` or `addFilterAfter`, for example a request-ID or API-key filter before `AuthorizationFilter`. **Don't annotate a security filter with `@Component`**, because Spring Boot automatically registers every `Filter` bean in Tomcat too. It would then run **twice**: once in Tomcat's chain and once inside the security chain.
```java
http.addFilterBefore(new ApiKeyFilter(), AuthorizationFilter.class);
```

**Follow-ups:**

### Q: Why can't my @RestControllerAdvice handle a 401 or 403 from Spring Security?
- `@RestControllerAdvice` only handles exceptions thrown **inside the `DispatcherServlet`**, from controllers and their arguments. Security filters run **before** the request ever reaches the `DispatcherServlet`, so their exceptions never get there.

- So you customize those responses in the security configuration with an **`AuthenticationEntryPoint`** for 401 and an **`AccessDeniedHandler`** for 403 (Security 7). The exception is method security, like `@PreAuthorize`, which runs inside the controller call, so its `AccessDeniedException` *does* pass through the `DispatcherServlet`.

---

### Q: Why does Spring Security need DelegatingFilterProxy at all? Why not register FilterChainProxy in Tomcat directly?
- Tomcat creates its filters on its own and early in startup, so they can't have Spring dependencies injected. `DelegatingFilterProxy` lets the actual security logic live in a normal **Spring bean**, with injection, configuration and AOP, which is looked up **lazily** on the first request.

- It also means Tomcat only sees **one filter**, while Spring manages any number of security chains and filters behind it.

---

### Q: How do you see which security filters run for a request?
- Set `logging.level.org.springframework.security=DEBUG`. At startup, Spring logs each chain with its list of filters, and for each request it logs `Securing GET /api/...`. At **TRACE** level it logs every filter as it runs, like `Invoking BasicAuthenticationFilter (7/12)`.

- `@EnableWebSecurity(debug = true)` prints even more detail per request, including the headers, but it logs sensitive data, so it's **for local debugging only**.
