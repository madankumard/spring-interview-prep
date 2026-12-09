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

## Security 2 — Core components — SecurityContextHolder, Authentication, AuthenticationManager, ProviderManager (supports()), AuthenticationProvider, UserDetailsService; ThreadLocal with @Async and virtual threads

**Answer:**
- The **current user** is stored as an **`Authentication`** object inside a **`SecurityContext`**, and that context is kept in the **`SecurityContextHolder`**. By default the holder uses a **`ThreadLocal`**, so any code on the request's thread can read the user with `SecurityContextHolder.getContext().getAuthentication()`, without passing it around.

- **Logging in** is done by the **`AuthenticationManager`**. Its usual implementation is the **`ProviderManager`**, which goes through a list of **`AuthenticationProvider`s** and asks each one whether it **`supports()`** that kind of credentials. The one used for username and password is **`DaoAuthenticationProvider`**: it loads the user with a **`UserDetailsService`** and checks the password with a **`PasswordEncoder`**.

- Because the context is **thread-bound**, it's **not visible on other threads**. An **`@Async`** method, an executor task or a `CompletableFuture` sees **no user** unless you propagate the context, for example with a **`TaskDecorator`** that wraps tasks in `DelegatingSecurityContextRunnable`. Virtual threads have the same behavior, since each one has its own `ThreadLocal`s.

**Key points:**
- **`Authentication` and its parts**: the **principal** is who the user is, usually a `UserDetails` object or a username. The **credentials** are the password, which Spring **erases** after a successful login. The **authorities** are the user's permissions, like `ROLE_USER`. **`isAuthenticated()`** says whether the token has been verified. The same interface is used **before** login, holding the raw username and password, and **after** login, holding the verified user.
```java
Authentication auth = SecurityContextHolder.getContext().getAuthentication();
auth.getName();          // "clerk"
auth.getAuthorities();   // [ROLE_USER]
```

- **`SecurityContextHolder` and its `ThreadLocal`**: the authentication filter puts the `Authentication` into the holder at the start of the request, and **`FilterChainProxy` clears it** at the end, because Tomcat reuses its threads. ShopLite's **`AuditorAware`** bean reads it to fill `@CreatedBy`. An anonymous request gets an **`AnonymousAuthenticationToken`** (`anonymousUser`, `ROLE_ANONYMOUS`), not `null`.

- **`AuthenticationManager` → `ProviderManager` → `AuthenticationProvider`**: `AuthenticationManager` is one method: `authenticate(token)` either returns a verified `Authentication` or throws an `AuthenticationException`. **`ProviderManager`** loops over its providers and calls **`supports(tokenClass)`** on each one, so `DaoAuthenticationProvider` handles `UsernamePasswordAuthenticationToken`, and a JWT provider handles `BearerTokenAuthenticationToken`. The **first provider that supports the token and succeeds** wins. If none support it, you get a `ProviderNotFoundException`.
```java
public interface AuthenticationProvider {
    Authentication authenticate(Authentication authentication) throws AuthenticationException;
    boolean supports(Class<?> authentication);    // "can I handle this kind of token?"
}
```

- **`UserDetailsService`, where users come from**: it has one method, **`loadUserByUsername(username)`**, which returns a `UserDetails` with the username, the **hashed** password, the authorities and account flags like locked or disabled. ShopLite currently uses an `InMemoryUserDetailsManager`, and later a JPA-backed implementation reads users from the database. `UserDetailsService` **only loads** the user: the **password check** is done by `DaoAuthenticationProvider` with the `PasswordEncoder`.

- **`@Async` loses the user**: `@Async` runs the method on a **pool thread**, whose `ThreadLocal` is empty, so `getAuthentication()` returns **`null`** there. The fix is to **copy the context when the task is submitted**. A **`TaskDecorator`** bean is applied by Spring Boot to the auto-configured `@Async` executor, and it wraps each task in **`DelegatingSecurityContextRunnable`**, which sets the caller's context on the pool thread and clears it afterwards.
```java
@Bean
TaskDecorator securityContextTaskDecorator() {
    return task -> DelegatingSecurityContextRunnable.create(task, null);  // null = capture the caller's context
}
```

- **Virtual threads**: with `spring.threads.virtual.enabled=true`, every request still runs on **one virtual thread** from start to finish, so `SecurityContextHolder` works normally inside the request. A new virtual thread you start, for example from `@Async`, has **empty `ThreadLocal`s**, just like a pool thread, so the same `TaskDecorator` fix applies.

**Follow-ups:**

### Q: Why not just switch SecurityContextHolder to MODE_INHERITABLETHREADLOCAL?
- `MODE_INHERITABLETHREADLOCAL` copies the context to a child thread **only when the thread is created**. Pool threads are created once and **reused**, so a pool thread keeps the context of the **first** user that triggered its creation, and later tasks run as the **wrong user**. That's a security bug.

- Wrapping each task (`DelegatingSecurityContextRunnable`, `DelegatingSecurityContextExecutor` or a `TaskDecorator`) copies the context **per task** and clears it afterwards, so it's always correct.

---

### Q: How do you get the current user in a controller?
- The cleanest way is a method parameter: **`@AuthenticationPrincipal UserDetails user`** gives you the principal, and an **`Authentication`** parameter gives you the whole token. Both are resolved from the security context, and they make the dependency visible in the method signature, which helps testing.

- Inside services, `SecurityContextHolder.getContext().getAuthentication()` works anywhere on the request thread. Many projects wrap it in a small `CurrentUser` helper bean, so the business code doesn't depend on Spring Security directly.

---

### Q: When would you write a custom AuthenticationProvider instead of a UserDetailsService?
- Implement **`UserDetailsService`** when you have normal username and password logins and only the **user storage** is different, for example your own `customers` table. Spring's `DaoAuthenticationProvider` still does the password check for you.

- Write a custom **`AuthenticationProvider`** when the **checking logic itself** is different: an API key, a one-time code or a call to an external system. Its `supports()` tells `ProviderManager` which token type it handles.
