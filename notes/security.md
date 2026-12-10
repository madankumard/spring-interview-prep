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

- **`SecurityFilterChain`, your configuration**: in ShopLite it's the `@Bean` in `SecurityConfig`. Every `http.xxx(...)` call **adds or configures a filter**: `httpBasic(...)` adds `BasicAuthenticationFilter`, `csrf(...)` configures `CsrfFilter`, and `authorizeHttpRequests(...)` configures `AuthorizationFilter`. Since **Spring Security 6**, this bean **replaces the removed `WebSecurityConfigurerAdapter`**.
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

## Security 3 — Username/password authentication flow

**Answer:**
- An **authentication filter** reads the username and password from the request: **`BasicAuthenticationFilter`** reads the `Authorization: Basic` header, and **`UsernamePasswordAuthenticationFilter`** reads a login form. It wraps them in an **unauthenticated `UsernamePasswordAuthenticationToken`** and passes it to the **`AuthenticationManager`**, which is a `ProviderManager`.

- `ProviderManager` hands the token to **`DaoAuthenticationProvider`**. That provider loads the user with **`UserDetailsService.loadUserByUsername`**, compares the raw password with the stored hash using **`PasswordEncoder.matches`**, and checks the account flags: locked, disabled and expired. If everything passes, it returns a **new, authenticated token** with the user's authorities and the password erased.

- The filter then stores that token in the **`SecurityContextHolder`**, so the rest of the request knows the user, and Spring publishes an **`AuthenticationSuccessEvent`**. If anything fails, an **`AuthenticationException`** such as `BadCredentialsException` is thrown, and the filter answers **401** for Basic or redirects to `/login?error` for form login.

**Key points:**
- **The full flow, step by step**:
```
Authorization: Basic Y2xlcms6Y2xlcmstcGFzcw==            (base64 of "clerk:clerk-pass")
 → BasicAuthenticationFilter      builds UsernamePasswordAuthenticationToken("clerk", "clerk-pass")  [authenticated=false]
 → ProviderManager                finds a provider whose supports() accepts that token type
 → DaoAuthenticationProvider
     → UserDetailsService.loadUserByUsername("clerk")    → UserDetails (hash "{bcrypt}$2a$10$...", ROLE_USER)
     → check: locked? disabled? expired?                  → LockedException / DisabledException
     → PasswordEncoder.matches("clerk-pass", hash)        → BadCredentialsException if false
     → returns new token(principal=UserDetails, credentials=null, authorities=[ROLE_USER])  [authenticated=true]
 → SecurityContextHolder.getContext().setAuthentication(token)  → controller sees "clerk"
```

- **Users from the database**: in a real app, `UserDetailsService` reads an **`app_users` table** through a JPA repository. It **only loads** the user and turns the entity into Spring's **`UserDetails`**, the object that holds the username, password hash, authorities and account flags. It throws **`UsernameNotFoundException`** when the user doesn't exist, and it **never checks the password** itself.
```java
public UserDetails loadUserByUsername(String username) {
    AppUser user = appUserRepository.findByUsername(username)
            .orElseThrow(() -> new UsernameNotFoundException(username));
    return User.withUsername(user.getUsername())
            .password(user.getPasswordHash())          // "{bcrypt}$2a$10$..."
            .roles(user.getRoles().toArray(String[]::new))
            .disabled(!user.isEnabled())
            .accountLocked(user.isLocked())
            .build();
}
```

- **Wiring is automatic**: if there's **exactly one `UserDetailsService` bean** and one **`PasswordEncoder` bean**, Spring Security builds the `DaoAuthenticationProvider` from them for you. If you declare **two** `UserDetailsService` beans, for example a leftover `InMemoryUserDetailsManager` next to the JPA one, Spring can't choose, so it **skips** this auto-setup, logs a warning, and logins stop working.

- **The password is never decrypted**: the database stores a **one-way hash** like BCrypt. On login, `PasswordEncoder.matches(raw, hash)` hashes the typed password with the **same salt**, which is stored inside the hash string, and compares the two results. The **`{bcrypt}` prefix** tells `DelegatingPasswordEncoder` which algorithm to use, so the algorithm can be changed later (Security 8).

- **Unknown user and wrong password look the same**: `DaoAuthenticationProvider` turns `UsernameNotFoundException` into the **same `BadCredentialsException`** as a wrong password, so the response doesn't reveal which usernames exist. This is called **user enumeration protection**. It even runs a fake password check for unknown users, so the **response time** doesn't give it away either.

- **Account status checks**: before the password is checked, a disabled account gives **`DisabledException`** and a locked one gives **`LockedException`**. Expired credentials give **`CredentialsExpiredException`** after the check. All of them are `AuthenticationException`s, so they produce a **401**, and Spring publishes a matching **failure event** like `AuthenticationFailureDisabledEvent`. That event is useful for audit logs or for counting failed logins to lock an account.

**Follow-ups:**

### Q: What's the difference between form login and HTTP Basic in this flow?
- Both build the same `UsernamePasswordAuthenticationToken` and use the same `ProviderManager`, `DaoAuthenticationProvider` and `UserDetailsService`. Only the **filter** and what happens **after** login are different.

- **Form login** (`UsernamePasswordAuthenticationFilter`) authenticates **once**, at `POST /login`, and saves the context in the **HTTP session**, so later requests are recognized by the `JSESSIONID` cookie. **HTTP Basic** sends the credentials on **every request** and is re-authenticated each time. That's simple for APIs and tools, but it runs the slow BCrypt check on every call, which is one reason real APIs use **tokens** (Security 9–11).

---

### Q: Why does UserDetailsService not check the password itself?
- It's about **separation of responsibilities**: `UserDetailsService` only knows **where users are stored**, like a database, LDAP or memory, and `DaoAuthenticationProvider` with the `PasswordEncoder` knows **how to verify** them.

- That way you can change the user store without touching the password logic, and Spring keeps the security-sensitive parts in its own code: the constant-time comparison, the fake check for unknown users and the account status checks.

---

### Q: What is the difference between UsernameNotFoundException and BadCredentialsException?
- `UsernameNotFoundException` is thrown by **your** `UserDetailsService` when the username doesn't exist, and `BadCredentialsException` is thrown by the provider when the password doesn't match.

- By default the provider **hides** `UsernameNotFoundException` and rethrows it as `BadCredentialsException` (`hideUserNotFoundExceptions = true`). So the client always gets the same generic 401 and can't use the login endpoint to find out which accounts exist.

## Security 4 — Configuring with SecurityFilterChain; multiple chains

**Answer:**
- Since **Spring Security 6**, you configure security by declaring one or more **`SecurityFilterChain` `@Bean`s** built with **`HttpSecurity`**, using the **lambda DSL**. The old way of extending **`WebSecurityConfigurerAdapter`** was deprecated in 5.7 and **removed in 6.0**, and so were `antMatchers`/`authorizeRequests`, which became `requestMatchers`/`authorizeHttpRequests`.

- You use **multiple chains** when different parts of the app need **different security setups**, not just different rules. For example, Actuator uses HTTP Basic with an ops role, the REST API is stateless with tokens, and a web UI uses form login with sessions and CSRF. Each chain gets a **`securityMatcher`** that says which requests it owns, and an **`@Order`**.

- `FilterChainProxy` tries the chains **in `@Order` order** and uses only the **first chain whose `securityMatcher` matches**. So specific chains get a **lower order number**, and the **catch-all chain** without a `securityMatcher` must come **last**. Spring even fails at startup if a catch-all chain is placed before another chain.

**Key points:**
- **One chain = one bean**: every `@Bean` method gets its **own `HttpSecurity`** instance, configures it, and returns `http.build()`. Each call like `httpBasic()`, `csrf()` or `sessionManagement()` only affects **that** chain, so the API chain can be stateless with CSRF disabled while another chain keeps sessions and CSRF.
```java
@Bean
@Order(2)
SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/api/**")                              // this chain owns /api/** only
        .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                .anyRequest().authenticated())
        .httpBasic(Customizer.withDefaults())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(AbstractHttpConfigurer::disable);
    return http.build();
}
```

- **`securityMatcher` vs `requestMatchers`**, a common confusion: **`securityMatcher(...)`** decides **whether this chain handles the request at all**, so it's how `FilterChainProxy` picks the chain. **`requestMatchers(...)`** inside `authorizeHttpRequests` defines **authorization rules within** the chain that was already picked. A request to `/actuator/metrics` never even reaches the API chain's rules.

- **Order and the catch-all chain**: `@Order(1)` for Actuator, `@Order(2)` for `/api/**`, and a **last chain with no `securityMatcher`** for everything else. Without a `securityMatcher`, a chain matches **any request**. If such a chain had a lower order than another chain, that other chain could **never** be reached, so Spring refuses to start with *"A filter chain that matches any request ... has already been configured"*.

- **Deny by default**: the catch-all chain should `permitAll` only the paths you really mean to expose and **`denyAll()`** everything else. That way, a new endpoint added outside `/api/**` by mistake is **blocked instead of public**, which is safer than ending with `anyRequest().permitAll()`.
```java
@Bean
@Order(3)
SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(auth -> auth
            .requestMatchers("/error", "/hello").permitAll()
            .anyRequest().denyAll());
    return http.build();
}
```

- **Remember `/error`**: when an exception isn't handled by a `@RestControllerAdvice`, Tomcat **forwards** to Spring Boot's `/error` endpoint, and since Spring Security 6 that **error dispatch goes through security too**. If `/error` isn't permitted in the chain that matches it, the real error, like a 500 with a message, turns into an **empty 401/403**, which hides the actual problem.

- **Each chain has its own filters**: the startup log shows one `Will secure <matcher> with filters: ...` line per chain. A chain without `httpBasic()` has **no `BasicAuthenticationFilter`**, so credentials sent to it are simply ignored. Its default **entry point** then answers **403** instead of 401 with `WWW-Authenticate`.

**Follow-ups:**

### Q: Why was WebSecurityConfigurerAdapter removed?
- It forced you to **extend a class** and override `configure(HttpSecurity)`, which made it awkward to have several configurations and mixed security setup with inheritance. It also hid how the beans were created.

- The **component-based** style uses plain `@Bean` methods that return a `SecurityFilterChain`, a `UserDetailsService` or a `PasswordEncoder`. That matches how the rest of Spring Boot is configured, and multiple chains become simply multiple beans with `@Order`.

---

### Q: When would you use multiple filter chains instead of one chain with more rules?
- When the parts of the app need **different authentication mechanisms or session behavior**. Examples are a stateless JWT API next to a session-based admin UI with form login, or Actuator with Basic auth next to an OAuth2 resource server. One chain can't be both stateless and session-based, or both CSRF-protected and CSRF-disabled.

- If only the **authorization rules** differ, for example "admins can delete, users can read", one chain with more `requestMatchers` rules is enough, and simpler.

---

### Q: What happens if a request matches none of the chains?
- If every chain has a `securityMatcher` and none matches, the request goes through **without any security filters**, so it's completely unprotected, and Spring doesn't warn you.

- That's why you add a **catch-all chain last**, with no `securityMatcher` and `denyAll()` for unknown paths. Every request is then handled by some chain.
