# Spring Security — Notes

## Security 1 — Filter chain — DelegatingFilterProxy → FilterChainProxy → SecurityFilterChain

**Answer:**
- Spring Security is built on **servlet filters**, and they run **before the request reaches the `DispatcherServlet`** and the controllers.
  - If a request isn't authenticated or allowed, it's rejected with 401 or 403 inside the filters, and the controller code never runs.

- There are three layers, like a chain of hand-offs:
  - Tomcat only knows its own filters, so Spring registers **one** filter there: **`DelegatingFilterProxy`**. Its only job is to pass the request on to Spring.
  - It passes it to a Spring bean called **`FilterChainProxy`**, the real entry point of Spring Security.
  - `FilterChainProxy` picks the matching **`SecurityFilterChain`** (the one I configured) and runs its filters in order.

- A **`SecurityFilterChain`** is what I configure as a `@Bean` with `HttpSecurity`.
  - It's a **request matcher plus an ordered list of security filters**, about 10–15 of them, each with **one job**: load the security context, check CSRF, authenticate with Basic or a JWT, translate exceptions into 401/403, and finally authorize the request.

**Key points:**
- **`DelegatingFilterProxy`, the bridge to Spring**:
  - Tomcat creates and manages its servlet filters itself, so it can't use Spring beans with injected dependencies directly.
  - `DelegatingFilterProxy` is a plain servlet filter registered in Tomcat, and on each request it **looks up the Spring bean** `springSecurityFilterChain` and passes the request to it.
  - In Spring Boot it's **registered automatically**, so you never write it yourself.
```
Tomcat filter chain:  ... → DelegatingFilterProxy → ... → DispatcherServlet → OrderController
                                   │ delegates to the bean "springSecurityFilterChain"
                                   ▼
                            FilterChainProxy → picks a SecurityFilterChain → runs its filters
```

- **`FilterChainProxy`, the single entry point**:
  - It holds **all** `SecurityFilterChain` beans and uses the **first chain that matches** the request.
  - It also does two jobs for every request:
  - It **rejects suspicious URLs**, such as ones containing `..` or encoded slashes (this check is called the **`HttpFirewall`**).
  - It **clears the logged-in user** after the request. Tomcat reuses threads, so without this, the next request on the same thread could see the previous user.
  
  Because every request passes through it, it's the best place for a breakpoint when debugging security.

- **`SecurityFilterChain`, your configuration**:
  - In ShopLite it's the `@Bean` in `SecurityConfig`.
  - Every `http.xxx(...)` call **adds or configures a filter**: `httpBasic(...)` adds `BasicAuthenticationFilter`, `csrf(...)` configures `CsrfFilter`, and `authorizeHttpRequests(...)` configures `AuthorizationFilter`.
  - Since **Spring Security 6**, this bean **replaces the removed `WebSecurityConfigurerAdapter`**.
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

- **Adding your own filter**:
  - You insert it at a fixed position with `addFilterBefore` or `addFilterAfter`, for example a request-ID or API-key filter before `AuthorizationFilter`.
  - **Don't annotate a security filter with `@Component`**, because Spring Boot automatically registers every `Filter` bean in Tomcat too.
  - It would then run **twice**: once in Tomcat's chain and once inside the security chain.
```java
http.addFilterBefore(new ApiKeyFilter(), AuthorizationFilter.class);
```

**Follow-ups:**

### Q: Why can't my @RestControllerAdvice handle a 401 or 403 from Spring Security?
- `@RestControllerAdvice` only handles exceptions thrown **inside the `DispatcherServlet`**, from controllers and their arguments.
  - Security filters run **before** the request ever reaches the `DispatcherServlet`, so their exceptions never get there.

- So you customize those responses in the security configuration with an **`AuthenticationEntryPoint`** for 401 and an **`AccessDeniedHandler`** for 403 (Security 7).
  - The exception is method security, like `@PreAuthorize`, which runs inside the controller call, so its `AccessDeniedException` *does* pass through the `DispatcherServlet`.

---

### Q: Why does Spring Security need DelegatingFilterProxy at all? Why not register FilterChainProxy in Tomcat directly?
- Tomcat creates its filters on its own and early in startup, so they can't have Spring dependencies injected.
  - `DelegatingFilterProxy` lets the actual security logic live in a normal **Spring bean**, with injection, configuration and AOP, which is looked up **lazily** on the first request.

- It also means Tomcat only sees **one filter**, while Spring manages any number of security chains and filters behind it.

---

### Q: How do you see which security filters run for a request?
- Set `logging.level.org.springframework.security=DEBUG`.
  - At startup, Spring logs each chain with its list of filters, and for each request it logs `Securing GET /api/...`.
  - At **TRACE** level it logs every filter as it runs, like `Invoking BasicAuthenticationFilter (7/12)`.

- `@EnableWebSecurity(debug = true)` prints even more detail per request, including the headers, but it logs sensitive data, so it's **for local debugging only**.

## Security 2 — Core components — SecurityContextHolder, Authentication, AuthenticationManager, ProviderManager (supports()), AuthenticationProvider, UserDetailsService; ThreadLocal with @Async and virtual threads

**Answer:**
- The **current user** is stored as an **`Authentication`** object inside a **`SecurityContext`**, and that context is kept in the **`SecurityContextHolder`**.
  - By default the holder uses a **`ThreadLocal`**, so any code on the request's thread can read the user with `SecurityContextHolder.getContext().getAuthentication()`, without passing it around.

- **Logging in** is done by the **`AuthenticationManager`**, usually a **`ProviderManager`**.
  - It keeps a list of **`AuthenticationProvider`s**, one per kind of login (password, JWT, API key…), and asks each one "can you handle this?" through **`supports()`**.

- For username and password, the provider is **`DaoAuthenticationProvider`**.
  - It loads the user with a **`UserDetailsService`** and checks the password with a **`PasswordEncoder`**.

- Because the context is **thread-bound**, it's **not visible on other threads**.
  - An **`@Async`** method, an executor task or a `CompletableFuture` sees **no user** unless you propagate the context, for example with a **`TaskDecorator`** that wraps tasks in `DelegatingSecurityContextRunnable`.
  - Virtual threads have the same behavior, since each one has its own `ThreadLocal`s.

**Key points:**
- **`Authentication` and its parts**:
  - The **principal** is who the user is, usually a `UserDetails` object or a username.
  - The **credentials** are the password, which Spring **erases** after a successful login.
  - The **authorities** are the user's permissions, like `ROLE_USER`.
  - **`isAuthenticated()`** says whether the token has been verified.
  - The same interface is used **before** login, holding the raw username and password, and **after** login, holding the verified user.
```java
Authentication auth = SecurityContextHolder.getContext().getAuthentication();
auth.getName();          // "clerk"
auth.getAuthorities();   // [ROLE_USER]
```

- **`SecurityContextHolder` and its `ThreadLocal`**:
  - The authentication filter puts the `Authentication` into the holder at the start of the request, and **`FilterChainProxy` clears it** at the end, because Tomcat reuses its threads.
  - ShopLite's **`AuditorAware`** bean reads it to fill `@CreatedBy`.
  - An anonymous request gets an **`AnonymousAuthenticationToken`** (`anonymousUser`, `ROLE_ANONYMOUS`), not `null`.

- **`AuthenticationManager` → `ProviderManager` → `AuthenticationProvider`**:
  - `AuthenticationManager` has one method, `authenticate(token)`.
  - It either returns a verified `Authentication` or throws an `AuthenticationException`.
  - **`ProviderManager`** asks each provider `supports(tokenType)`. A username/password token goes to `DaoAuthenticationProvider`, and a JWT token goes to the JWT provider.
  - The **first provider that supports the token and succeeds** wins. If no provider supports it, you get a `ProviderNotFoundException`.
```java
public interface AuthenticationProvider {
    Authentication authenticate(Authentication authentication) throws AuthenticationException;
    boolean supports(Class<?> authentication);    // "can I handle this kind of token?"
}
```

- **`UserDetailsService`, where users come from**:
  - It has one method, **`loadUserByUsername(username)`**, which returns a `UserDetails` with the username, the **hashed** password, the authorities and account flags like locked or disabled.
  - ShopLite currently uses an `InMemoryUserDetailsManager`, and later a JPA-backed implementation reads users from the database.
  - `UserDetailsService` **only loads** the user: the **password check** is done by `DaoAuthenticationProvider` with the `PasswordEncoder`.

- **`@Async` loses the user**:
  - `@Async` runs the method on a **pool thread**, whose `ThreadLocal` is empty, so `getAuthentication()` returns **`null`** there.
  - The fix is to **copy the context when the task is submitted**.
  - A **`TaskDecorator`** bean is applied by Spring Boot to the auto-configured `@Async` executor, and it wraps each task in **`DelegatingSecurityContextRunnable`**, which sets the caller's context on the pool thread and clears it afterwards.
```java
@Bean
TaskDecorator securityContextTaskDecorator() {
    return task -> DelegatingSecurityContextRunnable.create(task, null);  // null = capture the caller's context
}
```

- **Virtual threads**:
  - With `spring.threads.virtual.enabled=true`, every request still runs on **one virtual thread** from start to finish, so `SecurityContextHolder` works normally inside the request.
  - A new virtual thread you start, for example from `@Async`, has **empty `ThreadLocal`s**, just like a pool thread, so the same `TaskDecorator` fix applies.

**Follow-ups:**

### Q: Why not just switch SecurityContextHolder to MODE_INHERITABLETHREADLOCAL?
- `MODE_INHERITABLETHREADLOCAL` copies the context to a child thread **only when the thread is created**.
  - Pool threads are created once and **reused**, so a pool thread keeps the context of the **first** user that triggered its creation, and later tasks run as the **wrong user**.
  - That's a security bug.

- Wrapping each task (`DelegatingSecurityContextRunnable`, `DelegatingSecurityContextExecutor` or a `TaskDecorator`) copies the context **per task** and clears it afterwards, so it's always correct.

---

### Q: How do you get the current user in a controller?
- The cleanest way is a method parameter: **`@AuthenticationPrincipal UserDetails user`** gives you the principal, and an **`Authentication`** parameter gives you the whole token.
  - Both are resolved from the security context, and they make the dependency visible in the method signature, which helps testing.

- Inside services, `SecurityContextHolder.getContext().getAuthentication()` works anywhere on the request thread.
  - Many projects wrap it in a small `CurrentUser` helper bean, so the business code doesn't depend on Spring Security directly.

---

### Q: When would you write a custom AuthenticationProvider instead of a UserDetailsService?
- Implement **`UserDetailsService`** when you have normal username and password logins and only the **user storage** is different, for example your own `customers` table.
  - Spring's `DaoAuthenticationProvider` still does the password check for you.

- Write a custom **`AuthenticationProvider`** when the **checking logic itself** is different: an API key, a one-time code or a call to an external system.
  - Its `supports()` tells `ProviderManager` which token type it handles.

## Security 3 — Username/password authentication flow

**Answer:**
- An **authentication filter** reads the username and password from the request: **`BasicAuthenticationFilter`** reads the `Authorization: Basic` header, and **`UsernamePasswordAuthenticationFilter`** reads a login form.
  - It wraps them in an **unauthenticated `UsernamePasswordAuthenticationToken`** and passes it to the **`AuthenticationManager`**, which is a `ProviderManager`.

- `ProviderManager` hands the token to **`DaoAuthenticationProvider`**.
  - That provider loads the user with **`UserDetailsService.loadUserByUsername`**, compares the raw password with the stored hash using **`PasswordEncoder.matches`**, and checks the account flags: locked, disabled and expired.
  - If everything passes, it returns a **new, authenticated token** with the user's authorities and the password erased.

- The filter then stores that token in the **`SecurityContextHolder`**, so the rest of the request knows the user, and Spring publishes an **`AuthenticationSuccessEvent`**.
  - If anything fails, an **`AuthenticationException`** such as `BadCredentialsException` is thrown, and the filter answers **401** for Basic or redirects to `/login?error` for form login.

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

- **Users from the database**:
  - In a real app, `UserDetailsService` reads an **`app_users` table** through a JPA repository.
  - It **only loads** the user and turns the entity into Spring's **`UserDetails`**, the object that holds the username, password hash, authorities and account flags.
  - It throws **`UsernameNotFoundException`** when the user doesn't exist, and it **never checks the password** itself.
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

- **Wiring is automatic**:
  - If there's **exactly one `UserDetailsService` bean** and one **`PasswordEncoder` bean**, Spring Security builds the `DaoAuthenticationProvider` from them for you.
  - If you declare **two** `UserDetailsService` beans, for example a leftover `InMemoryUserDetailsManager` next to the JPA one, Spring can't choose, so it **skips** this auto-setup, logs a warning, and logins stop working.

- **The password is never decrypted**:
  - The database stores a **one-way hash** like BCrypt.
  - On login, `PasswordEncoder.matches(raw, hash)` hashes the typed password with the **same salt**, which is stored inside the hash string, and compares the two results.
  - The **`{bcrypt}` prefix** tells `DelegatingPasswordEncoder` which algorithm to use, so the algorithm can be changed later (Security 8).

- **Unknown user and wrong password look the same**:
  - `DaoAuthenticationProvider` turns `UsernameNotFoundException` into the **same `BadCredentialsException`** as a wrong password, so the response doesn't reveal which usernames exist.
  - This is called **user enumeration protection**.
  - It even runs a fake password check for unknown users, so the **response time** doesn't give it away either.

- **Account status checks**:
  - Before the password is checked, a disabled account gives **`DisabledException`** and a locked one gives **`LockedException`**.
  - Expired credentials give **`CredentialsExpiredException`** after the check.
  - All of them are `AuthenticationException`s, so they produce a **401**, and Spring publishes a matching **failure event** like `AuthenticationFailureDisabledEvent`.
  - That event is useful for audit logs or for counting failed logins to lock an account.

**Follow-ups:**

### Q: What's the difference between form login and HTTP Basic in this flow?
- Both build the same `UsernamePasswordAuthenticationToken` and use the same `ProviderManager`, `DaoAuthenticationProvider` and `UserDetailsService`.
  - Only the **filter** and what happens **after** login are different.

- **Form login** (`UsernamePasswordAuthenticationFilter`) authenticates **once**, at `POST /login`, and saves the context in the **HTTP session**, so later requests are recognized by the `JSESSIONID` cookie.
  - **HTTP Basic** sends the credentials on **every request** and is re-authenticated each time.
  - That's simple for APIs and tools, but it runs the slow BCrypt check on every call, which is one reason real APIs use **tokens** (Security 9–11).

---

### Q: Why does UserDetailsService not check the password itself?
- It's about **separation of responsibilities**: `UserDetailsService` only knows **where users are stored**, like a database, LDAP or memory, and `DaoAuthenticationProvider` with the `PasswordEncoder` knows **how to verify** them.

- That way you can change the user store without touching the password logic, and Spring keeps the security-sensitive parts in its own code: the constant-time comparison, the fake check for unknown users and the account status checks.

---

### Q: What is the difference between UsernameNotFoundException and BadCredentialsException?
- `UsernameNotFoundException` is thrown by **your** `UserDetailsService` when the username doesn't exist, and `BadCredentialsException` is thrown by the provider when the password doesn't match.

- By default the provider **hides** `UsernameNotFoundException` and rethrows it as `BadCredentialsException` (`hideUserNotFoundExceptions = true`).
  - So the client always gets the same generic 401 and can't use the login endpoint to find out which accounts exist.

## Security 4 — Configuring with SecurityFilterChain; multiple chains

**Answer:**
- Since **Spring Security 6**, you configure security by declaring one or more **`SecurityFilterChain` `@Bean`s** built with **`HttpSecurity`**, using the **lambda DSL**.
  - The old way of extending **`WebSecurityConfigurerAdapter`** was deprecated in 5.7 and **removed in 6.0**, and so were `antMatchers`/`authorizeRequests`, which became `requestMatchers`/`authorizeHttpRequests`.

- You use **multiple chains** when different parts of the app need **different security setups**, not just different rules.
  - For example, Actuator uses HTTP Basic with an ops role, the REST API is stateless with tokens, and a web UI uses form login with sessions and CSRF.
  - Each chain gets a **`securityMatcher`** that says which requests it owns, and an **`@Order`**.

- `FilterChainProxy` tries the chains **in `@Order` order** and uses only the **first chain whose `securityMatcher` matches**.
  - So specific chains get a **lower order number**, and the **catch-all chain** without a `securityMatcher` must come **last**.
  - Spring even fails at startup if a catch-all chain is placed before another chain.

**Key points:**
- **One chain = one bean**:
  - Every `@Bean` method gets its **own `HttpSecurity`** instance, configures it, and returns `http.build()`.
  - Each call like `httpBasic()`, `csrf()` or `sessionManagement()` only affects **that** chain, so the API chain can be stateless with CSRF disabled while another chain keeps sessions and CSRF.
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

- **`securityMatcher` vs `requestMatchers`**, a common confusion: **`securityMatcher(...)`** decides **whether this chain handles the request at all**, so it's how `FilterChainProxy` picks the chain.
  - **`requestMatchers(...)`** inside `authorizeHttpRequests` defines **authorization rules within** the chain that was already picked.
  - A request to `/actuator/metrics` never even reaches the API chain's rules.

- **Order and the catch-all chain**:
  - `@Order(1)` for Actuator, `@Order(2)` for `/api/**`, and a **last chain with no `securityMatcher`** for everything else.
  - Without a `securityMatcher`, a chain matches **any request**.
  - If such a chain had a lower order than another chain, that other chain could **never** be reached, so Spring refuses to start with *"A filter chain that matches any request ... has already been configured"*.

- **Deny by default**:
  - The catch-all chain should `permitAll` only the paths you really mean to expose and **`denyAll()`** everything else.
  - That way, a new endpoint added outside `/api/**` by mistake is **blocked instead of public**, which is safer than ending with `anyRequest().permitAll()`.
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

- **Remember `/error`**:
  - When an exception isn't handled by a `@RestControllerAdvice`, Tomcat **forwards** to Spring Boot's `/error` endpoint, and since Spring Security 6 that **error dispatch goes through security too**.
  - If `/error` isn't permitted in the chain that matches it, the real error, like a 500 with a message, turns into an **empty 401/403**, which hides the actual problem.

- **Each chain has its own filters**:
  - The startup log shows one `Will secure <matcher> with filters: ...` line per chain.
  - A chain without `httpBasic()` has **no `BasicAuthenticationFilter`**, so credentials sent to it are simply ignored.
  - Its default **entry point** then answers **403** instead of 401 with `WWW-Authenticate`.

**Follow-ups:**

### Q: Why was WebSecurityConfigurerAdapter removed?
- It forced you to **extend a class** and override `configure(HttpSecurity)`, which made it awkward to have several configurations and mixed security setup with inheritance.
  - It also hid how the beans were created.

- The **component-based** style uses plain `@Bean` methods that return a `SecurityFilterChain`, a `UserDetailsService` or a `PasswordEncoder`.
  - That matches how the rest of Spring Boot is configured, and multiple chains become simply multiple beans with `@Order`.

---

### Q: When would you use multiple filter chains instead of one chain with more rules?
- When the parts of the app need **different authentication mechanisms or session behavior**.
  - Examples are a stateless JWT API next to a session-based admin UI with form login, or Actuator with Basic auth next to an OAuth2 resource server.
  - One chain can't be both stateless and session-based, or both CSRF-protected and CSRF-disabled.

- If only the **authorization rules** differ, for example "admins can delete, users can read", one chain with more `requestMatchers` rules is enough, and simpler.

---

### Q: What happens if a request matches none of the chains?
- If every chain has a `securityMatcher` and none matches, the request goes through **without any security filters**, so it's completely unprotected, and Spring doesn't warn you.

- That's why you add a **catch-all chain last**, with no `securityMatcher` and `denyAll()` for unknown paths.
  - Every request is then handled by some chain.

## Security 5 — URL authorization — authorizeHttpRequests, requestMatchers; Role vs Authority (ROLE_ prefix)

**Answer:**
- URL authorization is configured with **`authorizeHttpRequests`** in a `SecurityFilterChain`.
  - Each rule pairs a **`requestMatchers(...)`** pattern, optionally with an HTTP method, with a check like `permitAll()`, `authenticated()`, `hasRole(...)` or `hasAuthority(...)`.
  - The checks run in the **`AuthorizationFilter`**, the last filter in the chain.

- Rules are checked **top to bottom and the first match wins**, so specific rules go first and **`anyRequest()`** goes last.
  - If no rule allows the request, it gets a **401** for an anonymous user or a **403** for a logged-in user.

- An **authority** is just a string the user has, like `order:cancel`.
  - A **role** is an authority whose name starts with **`ROLE_`**.
  - `hasRole("ADMIN")` really checks for the authority `ROLE_ADMIN`, while `hasAuthority("order:cancel")` checks the exact string.

**Key points:**
- **The old API is gone**:
  - `authorizeRequests()`, `antMatchers()` and `mvcMatchers()` were replaced in Spring Security 6 by **`authorizeHttpRequests()`** and **`requestMatchers()`**.
  - `requestMatchers` uses Spring MVC's **path patterns** when MVC is on the classpath, so `/api/orders` and `/api/orders/` are matched the way the controller sees them.
```java
http.authorizeHttpRequests(auth -> auth
        .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
        .requestMatchers(HttpMethod.DELETE, "/api/orders/**").hasAuthority("order:cancel")
        .anyRequest().authenticated());
```

- **Order matters, first match wins**:
  - `POST /api/products/**` would also match `POST /api/products/1/reviews`.
  - So the narrower reviews rule must come **before** the broad "admins write products" rule, or customers could never post a review.
  - Putting any rule **after `anyRequest()`** fails at startup with *"Can't configure requestMatchers after anyRequest"*.

- **`hasRole` adds the prefix for you**:
  - `hasRole("ADMIN")` and `hasAuthority("ROLE_ADMIN")` are the same check.
  - Passing `hasRole("ROLE_ADMIN")` fails at startup because Spring would look for `ROLE_ROLE_ADMIN`, and it tells you *"should not start with ROLE_ since it is automatically prepended"*.

- **Where authorities come from**:
  - The `UserDetailsService` builds them.
  - `User.withUsername(...).roles("ADMIN")` stores `ROLE_ADMIN`, and `.authorities("order:cancel")` stores the exact string.
  - The two methods **overwrite each other**, so when you need both, put everything in one `.authorities(...)` call.
```java
List<String> authorities = new ArrayList<>();
for (String role : user.getRoles()) {
    authorities.add("ROLE_" + role);
    authorities.addAll(PERMISSIONS_BY_ROLE.getOrDefault(role, Set.of()));
}
return User.withUsername(user.getUsername())
        .password(user.getPasswordHash())
        .authorities(authorities.toArray(String[]::new))
        .build();
```

- **Roles vs permissions in practice**:
  - **Roles** are coarse groups of people (`USER`, `ADMIN`), while **permissions** are fine-grained actions (`product:write`, `order:cancel`).
  - Checking permissions in the rules means that giving a new role a capability is a **data change**, not a code change to every security rule.

- **Other checks**:
  - `hasAnyRole("USER", "ADMIN")`, `hasAnyAuthority(...)`, `denyAll()`, and **`access(...)`** with a custom `AuthorizationManager` for logic like "only from the internal network".
  - URL rules protect **endpoints**.
  - For rules that depend on the data, like "only the order's owner", you use **method security** (`@PreAuthorize`).

**Follow-ups:**

### Q: What's the difference between hasRole and hasAuthority?
- Both check the user's **granted authorities**, the list of strings on the `Authentication`.
  - `hasAuthority("X")` checks for exactly `X`.

- `hasRole("X")` checks for **`ROLE_X`**, since a role is just an authority with the `ROLE_` prefix by convention.
  - The prefix lets you tell coarse roles apart from fine-grained permissions in the same list.

---

### Q: Why do you get a 403 even though the user has the role?
- The most common cause is a **prefix mismatch**: the DB or the token stores `ADMIN` but the rule says `hasRole("ADMIN")`, which looks for `ROLE_ADMIN`.
  - You either add the prefix when building authorities, or use `hasAuthority("ADMIN")`.

- Another cause is **rule order**: a broader rule higher up matched first.
  - With OAuth2 JWTs, scopes become **`SCOPE_xxx`** authorities, so `hasRole` won't match them either.

---

### Q: Should authorization be done at URL level or method level?
- **URL rules** are a good first line of defense: they're all in one place and they block whole areas early, for example "everything under `/api/admin` needs ADMIN".

- **Method security** sits closer to the business logic.
  - It works no matter which controller or URL calls the method, and it can check the actual data, like the order owner.
  - Real apps usually use **both**.

## Security 6 — Method security — @EnableMethodSecurity, @PreAuthorize vs @Secured

**Answer:**
- **Method security** puts authorization checks on **service methods** instead of URLs.
  - You turn it on with **`@EnableMethodSecurity`** on a configuration class and then annotate methods with `@PreAuthorize`, `@PostAuthorize`, `@Secured` and so on.
  - Spring wraps the bean in an **AOP proxy** that checks the rule before (or after) the method runs and throws **`AccessDeniedException`** if it fails.

- **`@PreAuthorize`** takes a **SpEL expression**, so it can check roles, authorities and **method arguments**, like `hasRole('ADMIN') or #customerEmail == authentication.name`.
  - **`@Secured`** only takes a **list of role names** like `"ROLE_ADMIN"`, with no expressions, and must be enabled with `securedEnabled = true`.

- It complements URL rules: URL rules block whole areas early, and method security protects the **business operation itself**, no matter which controller, scheduled job or listener calls it.
  - It's also the place for **data-based rules** like "only the owner can see this".

**Key points:**
- **What changed**:
  - `@EnableGlobalMethodSecurity` is **deprecated**.
  - Its replacement, **`@EnableMethodSecurity`**, has `prePostEnabled` **on by default**, uses the newer `AuthorizationManager` API, and can be put on any `@Configuration` class.
```java
@Configuration
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfig { ... }
```

- **`@PreAuthorize` with arguments**:
  - `#name` refers to a method parameter (this needs the `-parameters` compiler flag, which the Spring Boot parent turns on), and **`authentication`** is the current user.
  - That lets one annotation express "admins see everything, customers see only their own".
```java
@PreAuthorize("hasRole('ADMIN') or #customerEmail == authentication.name")
public List<OrderResponse> findOrderHistory(String customerEmail) { ... }
```

- **`@Secured` is simpler but limited**:
  - It takes role or authority names and checks that the user has **any one** of them.
  - It can't combine conditions or look at arguments, so `@PreAuthorize` is the usual choice.
  - JSR-250's **`@RolesAllowed`** (`jsr250Enabled = true`) is the standard Jakarta equivalent of `@Secured`.
```java
@Secured("ROLE_ADMIN")
public boolean deleteOrder(Long id) { ... }
```

- **`@PostAuthorize`** runs **after** the method and can check the result through **`returnObject`**, for example "the loaded order must belong to the caller".
  - The method has already run, so use it only for **reads**, never for methods with side effects.

- **It's AOP, so the AOP rules apply**:
  - The check runs only when the call goes **through the proxy**.
  - A **self-invocation** like `this.deleteOrder(id)` inside the same class skips it, and so do `private` methods.
  - Without `@EnableMethodSecurity` the annotations are **silently ignored**, with no error at all.

- **Exception handling gotcha**:
  - The `AccessDeniedException` is thrown **inside the controller call**, so a `@RestControllerAdvice` with a catch-all `@ExceptionHandler(Exception.class)` turns it into a **500**.
  - Rethrow security exceptions from the advice so the **`ExceptionTranslationFilter`** can answer with a proper 401 or 403.
```java
@ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
public void rethrowSecurityException(RuntimeException ex) {
    throw ex;
}
```

**Follow-ups:**

### Q: What's the difference between @PreAuthorize and @PostAuthorize?
- **`@PreAuthorize`** checks the rule **before** the method runs, so a denied call never touches the database.
  - It can use the method **arguments**.

- **`@PostAuthorize`** checks **after** the method returns and can use the **`returnObject`**, which is useful when you can only decide once the data is loaded.
  - Because the method has already run, it's only safe for **read-only** methods.

---

### Q: Why would you use method security if you already have URL rules?
- URL rules depend on **how** a method is reached.
  - If a new endpoint, a scheduled job or a message listener calls the same service method, the URL rule doesn't protect it.

- Method security guards the **operation itself**, and it can check **data**, like whether the order belongs to the caller.
  - URL rules can only see the path and the HTTP method.

---

### Q: Why is my @PreAuthorize being ignored?
- The usual causes are a missing **`@EnableMethodSecurity`**, or a call that **bypasses the proxy**: a self-invocation inside the same class, a `private` method, or an object created with `new` instead of injected by Spring.

- These are the same proxy limits as `@Transactional`, because method security is implemented with the same **Spring AOP** proxies.

## Security 7 — 401 vs 403 — AuthenticationEntryPoint vs AccessDeniedHandler

**Answer:**
- **401 Unauthorized** means **"I don't know who you are"**:
  - No credentials, wrong credentials, or an expired token.
  - **403 Forbidden** means **"I know who you are, but you're not allowed to do this"**.
  - The names are confusing because 401 is really about **authentication** and 403 about **authorization**.

- When a request is denied, the **`ExceptionTranslationFilter`** catches the exception and picks a handler.
  - For an **`AuthenticationException`**, or an `AccessDeniedException` for an **anonymous** user, it calls the **`AuthenticationEntryPoint`**, which answers 401.
  - For an `AccessDeniedException` for a **logged-in** user, it calls the **`AccessDeniedHandler`**, which answers 403.

- The defaults return an **empty body** or Boot's generic error page, so REST APIs usually register their own entry point and handler that return a consistent **JSON error** (for example `application/problem+json`).
  - They're configured with **`exceptionHandling(...)`** on the `SecurityFilterChain`.

**Key points:**
- **AuthenticationEntryPoint**:
  - Its `commence()` method starts authentication, so it tells the client how to log in.
  - For Basic auth that means a **401** with a **`WWW-Authenticate: Basic realm="..."`** header, which the HTTP spec requires on every 401.
  - For form login, the default entry point **redirects to the login page** instead.
```java
@Override
public void commence(HttpServletRequest request, HttpServletResponse response,
                     AuthenticationException ex) throws IOException {
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"ShopLite\"");
    problemWriter.write(request, response, HttpStatus.UNAUTHORIZED, "unauthorized",
            "Authentication is required to access this resource.");
}
```

- **AccessDeniedHandler**:
  - Its `handle()` method runs only when the user **is authenticated** but fails an authorization check.
  - That can be a URL rule in the `AuthorizationFilter` or a method-security annotation like `@PreAuthorize`.
  - It's a good place to **log who** was denied, which helps with audits.

- **Registering them**:
  - Set both in `exceptionHandling(...)`.
  - Also pass the entry point to **`httpBasic(...)`**, because `BasicAuthenticationFilter` calls **its own** entry point directly when the password is wrong, without going through `ExceptionTranslationFilter`.
```java
http.httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
    .exceptionHandling(ex -> ex
            .authenticationEntryPoint(entryPoint)
            .accessDeniedHandler(accessDeniedHandler));
```

- **Anonymous users get 401, not 403**:
  - An unauthenticated request runs as an **`AnonymousAuthenticationToken`**.
  - When that "user" is denied, `ExceptionTranslationFilter` sees it's anonymous and calls the **entry point**, because logging in might fix the problem.
  - A logged-in user gets the **access denied handler**, because logging in again wouldn't help.

- **Don't leak details**:
  - Return a generic message like *"Authentication is required"*.
  - Don't say whether the **username exists** or which authority is missing, since that helps attackers enumerate users and permissions.
  - Log the details on the server instead.

- **Method security exceptions must reach the filter**:
  - An `AccessDeniedException` from `@PreAuthorize` is thrown inside the controller call.
  - If a `@RestControllerAdvice` catches it first, the entry point and handler never run, so either **rethrow** it from the advice or map it there to the same JSON.

**Follow-ups:**

### Q: Where do these handlers sit in the filter chain?
- They're called by **`ExceptionTranslationFilter`**, which sits right **before the `AuthorizationFilter`**.
  - It wraps the rest of the chain in a try/catch, so when authorization throws, it can turn the exception into a 401 or 403 response.

- Exceptions thrown **before** it, for example inside `BasicAuthenticationFilter` on a bad password, never reach it.
  - That's why the Basic filter has its own entry point.

---

### Q: Why would you return 404 instead of 403?
- Sometimes even telling a user that a resource **exists** leaks information, for example another customer's order ID.
  - Returning **404** for "exists but not yours" hides that, and GitHub does this for private repositories.

- It's a deliberate design choice, usually made in the service or with `@PostAuthorize`.
  - The default 403 isn't wrong.

---

### Q: Can you handle these in @RestControllerAdvice instead?
- Only partly.
  - A `@RestControllerAdvice` sees only exceptions thrown **inside Spring MVC**, like method-security denials.
  - URL-level denials and failed logins happen in **filters**, before any controller runs, so the advice never sees them.

- So the security filter chain needs the **entry point and access denied handler** anyway.
  - Many teams route both through the same error format so all errors look alike.

## Security 8 — PasswordEncoder / DelegatingPasswordEncoder, BCrypt/Argon2, salting

**Answer:**
- Passwords are never stored or encrypted, they're **hashed** with a **one-way, deliberately slow** function.
  - At login, Spring hashes the typed password again and compares the two hashes with **`PasswordEncoder.matches(raw, stored)`**.
  - The `PasswordEncoder` interface has `encode()` for saving a new password and `matches()` for checking one.

- Spring's default is the **`DelegatingPasswordEncoder`**, which stores the algorithm as a **prefix** on the hash, like `{bcrypt}$2a$10$...`.
  - It **encodes** new passwords with the current default (**BCrypt**) but can still **match** older hashes like `{pbkdf2}` or `{sha256}`, so you can change algorithms without resetting everyone's password.

- Every modern algorithm adds a random **salt** per password, which is why the same password gives a **different hash** every time.
  - The salt is stored **inside** the hash string, so no extra column is needed.
  - Good choices today are **Argon2id**, **BCrypt**, scrypt or PBKDF2, never plain MD5 or SHA-256.

**Key points:**
- **Why slow hashing**:
  - A fast hash like SHA-256 lets an attacker with a stolen database try **billions of guesses per second** on a GPU.
  - BCrypt and Argon2 have a **work factor** that makes each check take around 100–500 ms.
  - A user doesn't notice that once at login, but it makes brute force impractical.

- **What a BCrypt hash contains**:
  - `{bcrypt}$2a$12$<22-char salt><31-char hash>`.
  - `{bcrypt}` is the delegating prefix, `2a` the BCrypt version, **`12` the cost**, meaning 2¹² rounds, and then the salt and the hash.
  - Each +1 in cost **doubles** the time.

- **Salting**:
  - A salt is a random value mixed in before hashing.
  - It stops **rainbow tables** (precomputed hash lists) from working and makes two users with the same password get **different hashes**, so cracking one doesn't reveal the other.
  - Spring generates it automatically, so you never handle salts yourself.

- **Configuring the encoder**:
  - `PasswordEncoderFactories.createDelegatingPasswordEncoder()` gives BCrypt with cost 10.
  - To raise the cost or change the default algorithm, build the `DelegatingPasswordEncoder` yourself and keep the old ids in the map, so existing hashes still match.
```java
@Bean
PasswordEncoder passwordEncoder() {
    String defaultId = "bcrypt";
    Map<String, PasswordEncoder> encoders = Map.of(
            "bcrypt", new BCryptPasswordEncoder(12),
            "pbkdf2", Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8());
    return new DelegatingPasswordEncoder(defaultId, encoders);
}
```

- **Upgrading hashes on login**:
  - Implement **`UserDetailsPasswordService`** next to your `UserDetailsService`.
  - After a successful login, `DaoAuthenticationProvider` asks the encoder **`upgradeEncoding(storedHash)`**.
  - That's true for an old algorithm or a lower cost, and then Spring re-hashes the **raw password it just checked** and calls `updatePassword` to save it.
  - This is the only moment you have the plain password, so this **lazy migration** is how you move users to a stronger hash.
```java
@Override
@Transactional
public UserDetails updatePassword(UserDetails user, String newEncodedPassword) {
    appUserRepository.findByUsername(user.getUsername())
            .ifPresent(appUser -> appUser.changePasswordHash(newEncodedPassword));
    return User.withUserDetails(user).password(newEncodedPassword).build();
}
```

- **Argon2 vs BCrypt**:
  - **Argon2id** won the Password Hashing Competition and is OWASP's first choice, because it's **memory-hard** and therefore expensive on GPUs.
  - In Spring it's `Argon2PasswordEncoder.defaultsForSpring5_8()` and needs **Bouncy Castle** on the classpath.
  - **BCrypt** is still perfectly acceptable, it's Spring's default, and it limits passwords to **72 bytes**.

**Follow-ups:**

### Q: Why not just encrypt passwords?
- Encryption is **reversible**: anyone who gets the key, an insider or an attacker who breaches the server, can decrypt **every** password.
  - Hashing is **one-way**, so the system can check a password but can never recover it.

- That's also why "forgot password" flows send a **reset link** and never your old password.

---

### Q: How would you migrate users from MD5 hashes to BCrypt?
- Keep the old encoder in the `DelegatingPasswordEncoder` map under its id (for example `{MD5}`), so old users can still log in.
  - Set **BCrypt as the default** for encoding.

- Implement **`UserDetailsPasswordService`**, so each user's hash is **re-encoded on their next successful login**.
  - For users who never come back, you can wrap the old hash inside BCrypt, i.e. bcrypt(md5) as a one-off batch, or force a password reset.

---

### Q: How do you choose the BCrypt cost factor?
- Pick the **highest cost** that keeps a single check at about **a few hundred milliseconds** on your production hardware, and raise it over the years as hardware gets faster.
  - The cost is stored in each hash, so old and new costs can coexist.

- Remember that with **Basic auth every request** does this check.
  - That's a big reason APIs exchange the password once for a **token**: a token is checked quickly, without re-hashing the password.

---

### Q: Does the browser send the password to the server in plain text?
- **Yes.**
  - A form login sends `password=admin-pass` in the POST body, and HTTP Basic sends `Authorization: Basic YWRtaW46YWRtaW4tcGFzcw==`, which is only **Base64-encoded**, not encrypted, so anyone can decode it.

- What protects it is **TLS (HTTPS)**: the whole request, including headers, cookies and body, is encrypted before it leaves the browser, and the server decrypts it to check the password.
  - Over plain `http://` it really is readable on the network, which is fine on `localhost` but **never in production**.

- The server compares it with `PasswordEncoder.matches(raw, storedHash)` against the stored **BCrypt hash**, then discards it.
  - Spring Security even **erases credentials** from the `Authentication` after login, and the database only holds the hash.

- **Hashing in the browser doesn't help**:
  - Whoever steals the browser's hash can just send that hash, so it becomes the new password ("pass-the-hash").
  - The standard is **plain password over HTTPS + hashing on the server**.

- On top of that: **HSTS** (tells browsers to always use HTTPS), **rate limiting** on login, never **logging** request bodies or `Authorization` headers, and with OAuth2 the password is typed **only on the authorization server**.

## Security 9 — Session vs token auth; SessionCreationPolicy.STATELESS

**Answer:**
- With **session-based** (stateful) auth, the user logs in once and the server keeps the logged-in `SecurityContext` in an **`HttpSession`** in its memory.
  - The browser gets back only a random **`JSESSIONID` cookie** and sends it on every request, and the server looks the session up by that ID.

- With **token-based** (stateless) auth, the server **remembers nothing** between requests.
  - Every request carries its own proof, usually a signed **JWT** in `Authorization: Bearer ...` (or Basic credentials), and the server verifies it each time.

- **`SessionCreationPolicy.STATELESS`** tells Spring Security never to **create or use** an `HttpSession` for storing the security context.
  - It's what you set on a token-based API.
  - Session-based login suits **server-rendered web apps** in a browser, and tokens suit **REST APIs**, mobile apps and microservices.

**Key points:**
- **The four policies**:
  - **`IF_REQUIRED`** (the default) creates a session only when needed, for example after a form login.
  - **`ALWAYS`** creates one on every request.
  - **`NEVER`** won't create one but uses an existing one.
  - **`STATELESS`** never creates or uses one for security.
```java
http.sessionManagement(session -> session
        .sessionCreationPolicy(SessionCreationPolicy.STATELESS));
```

- **Sessions in practice**:
  - After a **form login**, Spring saves the `SecurityContext` in the session.
  - On later requests the **`SecurityContextHolderFilter`** loads it back, so the password isn't checked again.
  - Spring also **changes the session ID at login** (**session fixation protection**), so an attacker who planted a session ID before login can't reuse it.

- **Downsides of sessions**:
  - The session lives in **one server's memory**.
  - With several instances you need **sticky sessions** or a shared store like **Spring Session with Redis**.
  - Because the browser sends cookies automatically, session apps also need **CSRF protection**.

- **Downsides of tokens**:
  - A self-contained JWT is valid until it **expires**, so **logout and revocation** are hard.
  - You use short-lived access tokens plus refresh tokens, or a denylist.
  - Tokens are also bigger than a session ID, and if one is stolen it works from anywhere until it expires.

- **Cookie hardening for sessions**: the `JSESSIONID` cookie **is** the credential, so it should be **`HttpOnly`** (JavaScript can't read it, which helps against XSS), **`Secure`** (sent only over HTTPS) and **`SameSite=Lax/Strict`** (helps against CSRF), with an idle **timeout**.
```yaml
server:
  servlet:
    session:
      timeout: 15m
      cookie:
        http-only: true
        secure: true
        same-site: lax
```

- **Mixing both is common**: a **stateless `/api/**` chain** for clients and a **session-based chain** with form login for an admin UI, each with its own `SecurityFilterChain` and its own session policy.

**Follow-ups:**

### Q: Why is CSRF protection usually disabled for stateless APIs?
- CSRF works because the browser **automatically attaches cookies** to a request that another site triggers.
  - With a token in the `Authorization` header there's nothing automatic to abuse, because the attacker's page can't read or attach your token.

- So `csrf().disable()` is safe **only** when authentication doesn't rely on cookies.
  - If you store a JWT in a cookie, you need CSRF protection again.

---

### Q: How do you scale session-based apps horizontally?
- **Sticky sessions** make the load balancer send each user to the same instance.
  - That's simple, but a user's session is lost if the instance dies.

- **Spring Session** moves the `HttpSession` into **Redis** or a database, so any instance can serve any user.
  - You add the dependency, and the code using `HttpSession` stays the same.

---

### Q: Does STATELESS mean the app never creates any session?
- It means **Spring Security** won't create or use a session for the security context.
  - Other code, like your own controller calling `request.getSession()`, can still create one.

- It also turns off things that depend on the session, like **saving the original request** to redirect back after login.
  - That's why **form login doesn't work** with `STATELESS`.

---

### Q: How does session-cookie authentication work step by step?
- At login (`POST /login`), Spring Security checks the password, creates an **`HttpSession`** (a map in server memory), and stores the **`SecurityContext`** in it under `SPRING_SECURITY_CONTEXT`.
  - It answers with `Set-Cookie: JSESSIONID=<random id>; HttpOnly`, so **only the ID** goes to the browser, never the user data.

- The browser keeps the cookie in its **cookie jar** and attaches `Cookie: JSESSIONID=...` to **every** later request to that domain **automatically**.
  - `SecurityContextHolderFilter` uses `HttpSessionSecurityContextRepository` to load the user from the session for each request, and logout **invalidates** the session.

- At login Spring **changes the session ID** (session fixation protection), so an ID an attacker planted before login becomes useless.
  - The session expires on the server after inactivity (`server.servlet.session.timeout`, default 30 min).
  - A cookie without `Max-Age` is deleted when the browser closes.

- The important cookie attributes are **`HttpOnly`** (JavaScript can't read it), **`Secure`** (sent only over HTTPS) and **`SameSite`** (`Lax` blocks cross-site POSTs, `Strict` blocks all cross-site requests).
  - Because the cookie is sent automatically, **CSRF protection** must stay on.

- An SPA on another origin must call `fetch(..., { credentials: 'include' })`, and the server must answer with **`Access-Control-Allow-Credentials: true`** and an explicit origin.
  - To scale across instances, use **sticky sessions** or **Spring Session** with Redis or JDBC, because the session otherwise lives in one server's memory.

## Security 10 — JWT structure (header, payload, signature); signed vs encrypted

**Answer:**
- A **JWT (JSON Web Token)** is a compact token made of **three Base64URL-encoded parts separated by dots**: `header.payload.signature`.
  - The **header** says how the token is signed (for example `{"alg":"RS256","kid":"..."}`).
  - The **payload** holds the **claims**, which are facts about the user like `sub`, `exp` and roles.
  - The **signature** proves the first two parts were created by the issuer and **haven't been changed**.

- A normal JWT is **signed, not encrypted** (technically a **JWS**).
  - Anyone who has the token can **Base64-decode and read** the payload, but nobody can **change** it without breaking the signature.
  - So it gives you **integrity and authenticity**, not **confidentiality**: never put passwords or sensitive personal data in it.

- An **encrypted JWT (JWE)** has **five parts**, and its payload can only be read with the decryption key.
  - It's used when the claims themselves are secret.
  - Most APIs only need signed tokens sent over **HTTPS**, since HTTPS already hides the token in transit.

**Key points:**
- **Standard claims** (registered claim names): **`iss`** is the issuer (who created the token), **`sub`** the subject (usually the user ID or username), **`aud`** the audience (which API the token is for), **`exp`** the expiry time, **`iat`** when it was issued, **`nbf`** "not valid before", and **`jti`** a unique token ID, useful for revocation.
  - You can add your own **custom claims**, like `authorities`.
```json
{ "iss": "http://localhost:8080", "sub": "clerk", "aud": ["shoplite-api"],
  "iat": 1765512000, "exp": 1765512900, "jti": "6f1c...", "authorities": ["ROLE_USER", "order:create"] }
```

- **Symmetric vs asymmetric signing**:
  - **HS256** uses **one shared secret** to both sign and verify, so every service that verifies tokens could also **create** them.
  - **RS256/ES256** sign with a **private key** that only the issuer has, and verify with a **public key** that you can share freely, which is why they're the standard choice for many services.

- **How the key pair is linked**:
  - Both keys are **generated together** from the same two huge secret **prime numbers**.
  - Their product is shared by both keys, and the private part can only be calculated if you know the primes.
  - Multiplying primes is easy, but working **backwards** from the product to the primes is practically impossible, so publishing the public key gives nothing away.

- **Signing and verifying in simple terms**:
  - The issuer makes a **fingerprint** (SHA-256 hash) of `header.payload` and **locks** it with the **private key**, and that locked value is the signature.
  - The verifier **opens** the signature with the **public key** to get the original fingerprint, computes a fresh fingerprint of the token it received, and **compares** them.
  - If they match, the token is genuine and unchanged.
  - The private key is used **only to sign**, and the public key **only to verify**.

- **Generating an RSA key pair** (run in **Git Bash**, which ships with `openssl`): the first command creates a 2048-bit **private key** in PKCS#8 format (`BEGIN PRIVATE KEY`).
  - The second **derives the public key** from it (`BEGIN PUBLIC KEY`), which works because the private key file contains everything needed to produce its partner.
  - Keep the private key out of Git, for example in a git-ignored `secrets/` folder or a vault.
```bash
mkdir -p secrets/jwt
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out secrets/jwt/private.pem
openssl pkey -in secrets/jwt/private.pem -pubout -out secrets/jwt/public.pem
```

- **Issuing a token in Spring**:
  - `JwtEncoder` (backed by **Nimbus JOSE + JWT**) takes a `JwsHeader` and a `JwtClaimsSet` and returns the signed compact string.
  - The **`kid`** (key ID) in the header tells verifiers **which key** to use, which makes **key rotation** possible.
```java
JwtClaimsSet claims = JwtClaimsSet.builder()
        .issuer(issuer).subject(authentication.getName()).audience(List.of(audience))
        .issuedAt(now).expiresAt(now.plus(ttl)).id(UUID.randomUUID().toString())
        .claim("authorities", authorities)
        .build();
JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(keyId).build();
String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
```

- **How verification works**:
  - The server recomputes the signature over `header.payload` with the key and compares it, then checks **`exp`, `iss` and `aud`**.
  - Change one character of the payload, like `"sub":"clerk"` to `"sub":"admin"`, and the signature no longer matches, so the token is rejected.

- **Classic pitfalls**:
  - The token's header says which algorithm was used, and the attacker writes that header.
  - So a server must never just trust it:
  - **`alg: none`** means "not signed". A server that accepts it accepts any forged token.
  - **Algorithm confusion**: the attacker switches `RS256` to `HS256` and signs with the **public key** as if it were a shared secret. A careless server verifies it with that same public key, and the fake token passes.
  - The fix is to configure the **expected algorithm and key on the server**, which Nimbus supports.

**Follow-ups:**

### Q: Is it safe to store user data in a JWT?
- Only **non-sensitive** data, because anyone who gets the token can read the payload with a simple Base64 decode.
  - IDs, usernames, roles and permissions are fine.
  - Passwords, card numbers or medical data are not.

- Keep tokens **small** too: they're sent with **every request**, and big tokens slow requests and can exceed header size limits.

---

### Q: What's the difference between JWS and JWE?
- **JWS** (signed) protects **integrity**:
  - The content is readable but tamper-proof.
  - It has **3 parts**.

- **JWE** (encrypted) protects **confidentiality**:
  - The content can't be read without the key.
  - It has **5 parts** (header, encrypted key, IV, ciphertext and auth tag).
  - You can also **nest** them, signing first and then encrypting, when you need both.

---

### Q: Why use RS256 instead of HS256?
- With **HS256**, every service that verifies tokens holds the **same secret** as the issuer, so if any one service leaks it, attackers can **mint valid tokens**.

- With **RS256**, only the auth server holds the **private key**.
  - Resource servers get the **public key**, often fetched from a **JWKS endpoint**, so they can verify tokens but never create them.

## Security 11 — Implementing JWT — custom filter vs OAuth2 Resource Server

**Answer:**
- There are two ways to accept JWTs in Spring.
  - The old, hand-made way is a **custom `OncePerRequestFilter`**: it reads the `Authorization: Bearer` header, parses and verifies the token with a library like jjwt, and puts an `Authentication` into the `SecurityContextHolder` itself.
  - The modern way is Spring Security's built-in **OAuth2 Resource Server** support, `http.oauth2ResourceServer(oauth2 -> oauth2.jwt(...))`, which does all of that for you.

- The resource server adds a **`BearerTokenAuthenticationFilter`**.
  - It passes the token to a **`JwtDecoder`** (Nimbus), which checks the **signature, `exp`/`nbf`, `iss` and `aud`**.
  - A **`JwtAuthenticationConverter`** then maps claims to authorities, and the result is a **`JwtAuthenticationToken`** in the security context.

- The built-in way is preferred because it's **well tested and follows the standards**: correct 401 responses, picking up new signing keys automatically, and the same setup for Keycloak, Auth0 or your own issuer.
  - A custom filter means writing security-critical code yourself, and it usually misses details like checking the algorithm, allowing for small clock differences, and proper error responses.

**Key points:**
- **Configuring the chain**:
  - One line turns on Bearer authentication for the chain.
  - The API becomes **stateless** for real: no session, no password check per request, and **no database lookup**, because everything comes from the signed claims.
```java
http.oauth2ResourceServer(oauth2 -> oauth2
        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
        .authenticationEntryPoint(authenticationEntryPoint));
```

- **The `JwtDecoder` decides what's trusted**:
  - With your own key pair, build it from the **public key** and pin the **algorithm**.
  - With an external identity provider you just set **`issuer-uri`** or **`jwk-set-uri`**, and Spring fetches the public keys from the provider's JWKS endpoint.
```java
NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey)
        .signatureAlgorithm(SignatureAlgorithm.RS256).build();
decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefaultWithIssuer(issuer),
        new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, aud -> aud != null && aud.contains(audience))));
```

- **Mapping claims to authorities**:
  - By default Spring reads the **`scope`/`scp`** claim and adds a **`SCOPE_`** prefix, so `scope: "orders.read"` becomes `SCOPE_orders.read`.
  - If your token has a different claim, like ShopLite's `authorities`, configure a `JwtGrantedAuthoritiesConverter` with your **claim name** and **prefix**, or `hasRole`/`hasAuthority` won't match.
```java
JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
authorities.setAuthoritiesClaimName("authorities");
authorities.setAuthorityPrefix("");
JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
converter.setJwtGrantedAuthoritiesConverter(authorities);
```

- **Error responses follow RFC 6750**:
  - A missing token gives **401** with `WWW-Authenticate: Bearer`.
  - An invalid or expired token gives **401** with `Bearer error="invalid_token", error_description="Jwt expired at ..."`, and a valid token without permission gives **403**.
  - As with `httpBasic`, a custom entry point must be passed to **`oauth2ResourceServer(...)`** too, because the bearer filter calls it directly when a token is bad.

- **Issuing vs validating are separate jobs**:
  - The **resource server** only **validates** tokens.
  - Issuing them belongs to an **authorization server**, like Keycloak, Auth0, Okta or Spring Authorization Server.
  - A small app can issue its own tokens with `JwtEncoder` from a login endpoint, but then **you** own key storage, rotation and revocation.

**Follow-ups:**

### Q: When would you still write a custom JWT filter?
- Almost never today.
  - Maybe for a legacy token format that isn't a standard JWT, or an unusual header or cookie location.
  - Even then, Spring lets you plug in a custom **`BearerTokenResolver`** or **`AuthenticationProvider`** instead of replacing the whole flow.

- If you do write one, extend `OncePerRequestFilter`, put it **before `AuthorizationFilter`**, never trust the token's `alg` header, and always check `exp`, `iss` and `aud`.

---

### Q: Does the resource server hit the database on every request?
- No.
  - The `JwtDecoder` checks the signature with the **public key in memory** and builds the authorities from the claims, so no `UserDetailsService` is involved.
  - That's the main performance win over Basic auth.

- The flip side is that a token **stays valid until it expires**, even if the user is disabled or loses a role.
  - That's why access tokens are kept **short-lived**.

---

### Q: How does the resource server get the public key from Keycloak?
- You set `spring.security.oauth2.resourceserver.jwt.issuer-uri`.
  - At startup Spring reads the issuer's **OpenID discovery document** (`/.well-known/openid-configuration`), finds the **`jwks_uri`**, and downloads the public keys.

- It matches each token's **`kid`** header against those keys and refreshes them when an unknown `kid` appears.
  - That's how the identity provider can **rotate keys** without breaking your service.

## Security 12 — Access vs refresh tokens, expiry, revocation; logout in stateless vs stateful apps

**Answer:**
- An **access token** is the short-lived token (typically **5–15 minutes**) sent with every API call.
  - It's checked **without** a database lookup, so it **can't easily be revoked** and just expires.
  - A **refresh token** is a **long-lived** credential (days or weeks) that's used **only** at the token endpoint to get a new access token when the old one expires, so the user doesn't have to log in again.

- The split gives a good trade-off: a stolen access token is useful only for minutes, and the refresh token is checked against the **server's database** on every use.
  - So the server can **revoke** it, refuse it for a disabled user, and pick up **role changes** when the next access token is issued.

- **Logout differs by style.**
  - In a **stateful** (session) app, logout **invalidates the session** on the server, and it takes effect immediately.
  - In a **stateless** (token) app, the server **revokes the refresh tokens**, and the client throws away its access token.
  - The access token itself stays valid until `exp` unless you keep a **denylist** of revoked token IDs (`jti`).

**Key points:**
- **Refresh tokens are usually opaque, random strings**, not JWTs: for example 32 random bytes from `SecureRandom`.
  - The server stores only a **SHA-256 hash** of each one, so a leaked database table can't be used to log in.
  - A fast hash is fine here, unlike for passwords, because the token is long and random, so it can't be guessed.
```java
byte[] bytes = new byte[32];
secureRandom.nextBytes(bytes);
String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
String tokenHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(UTF_8)));
```

- **Rotation**:
  - Every time a refresh token is used, the server **revokes it and issues a new one**, so each refresh token works only **once**.
  - If an already-used token shows up again, it was probably **stolen**, so the server revokes **all** of that user's refresh tokens.
  - This is **reuse detection**, and it forces the real user to log in again.
```java
if (current.isRevoked()) {
    repository.revokeAllActive(current.getUsername(), now);   // must COMMIT despite the exception below
    throw new InvalidRefreshTokenException("Refresh token was already used");
}
current.revoke(now);
String next = issue(current.getUsername());
```

- **Transaction gotcha**:
  - Reuse detection revokes tokens **and then throws**.
  - A `RuntimeException` normally **rolls back** the transaction, which would undo the revocation, so the method needs **`@Transactional(noRollbackFor = InvalidRefreshTokenException.class)`**.

- **Reload the user on refresh**:
  - Issue the new access token from the **current** `UserDetails` (load it again), not from claims copied out of the old token.
  - That way a **disabled or locked** user can't refresh, and **role changes** show up within one access-token lifetime.

- **Revoking access tokens early**, when you really need it: keep a **denylist of `jti` values** (in Redis, with a TTL equal to the token's remaining lifetime) and check it in a custom validator.
  - Or use **opaque access tokens with introspection**, where the resource server asks the auth server on every request.
  - Both bring back the server-side state that JWTs avoid, so most systems rely on **short expiry** instead.

- **Where clients store tokens**:
  - Browser apps should keep the refresh token in an **`HttpOnly`, `Secure`, `SameSite` cookie** (or use a backend-for-frontend), not in `localStorage`, where any XSS can read it.
  - Mobile apps use the platform's **secure storage** (Keychain/Keystore).

**Follow-ups:**

### Q: Why not just make the access token long-lived?
- Because an access token **can't be revoked** without server-side state.
  - If a 30-day JWT is stolen, the attacker has 30 days of access, and changing roles or disabling the user has no effect until it expires.

- Short access tokens limit that damage to minutes, and the refresh step is the point where the server **re-checks** the user and can say no.

---

### Q: Why should refresh tokens be rotated?
- Without rotation, a stolen refresh token works for its whole lifetime, possibly weeks, **side by side** with the real user, and nobody notices.

- With rotation, the thief and the real user end up holding the **same old token**.
  - Whoever uses it second triggers **reuse detection**, all tokens are revoked, and the theft is contained.

---

### Q: How does logout work with JWT?
- The client deletes its tokens, and the server **revokes the refresh token(s)**, so no new access tokens can be minted.
  - The current access token keeps working until it expires, which is acceptable when it lives only a few minutes.

- If you need instant logout, for example after a security incident or a "log out everywhere" button, add a **`jti` denylist** or switch to **opaque tokens with introspection**, accepting the extra lookup per request.

## Security 13 — OAuth2 roles; OAuth2 vs OIDC vs JWT

**Answer:**
- **OAuth2** is an **authorization (delegation) framework**:
  - It lets an app access an API **on behalf of a user** without ever seeing the user's password.
  - It defines **four roles**: the **resource owner** (the user), the **client** (the app that wants access), the **authorization server** (logs the user in and issues tokens), and the **resource server** (the API that accepts the tokens).

- **OIDC (OpenID Connect)** is a thin **identity layer on top of OAuth2**.
  - Plain OAuth2 only says "this token may call this API".
  - OIDC adds **authentication**: an **ID token** that says **who the user is**, the `openid` scope, a **UserInfo** endpoint and a **discovery document**.

- **JWT** is just a **token format**:
  - A signed JSON payload.
  - It's not a protocol.
  - OAuth2 access tokens **may** be JWTs or opaque strings, while OIDC ID tokens are **always** JWTs.
  - So the comparison is: OAuth2 = **authorization protocol**, OIDC = **login protocol** built on it, JWT = **format** they often use.

**Key points:**
- **The four roles with a real example**:
  - You (**resource owner**) let a print-shop app (**client**) read your Google Photos.
  - Google's login page (**authorization server**) asks for your consent and gives the app an access token.
  - The Photos API (**resource server**) checks that token and returns the photos.
  - The print shop never sees your Google password.

- **Where each role shows up in a JWT access token**:
  - `iss` is the **authorization server** that issued it, `sub` is the **resource owner**, `aud` is the **resource server** it's meant for, and `azp` / `client_id` is the **client** that requested it.
  - `scope` lists **what the client may do** on the user's behalf.
```json
{ "iss": "https://auth.shoplite.com", "sub": "clerk", "aud": "shoplite-api",
  "azp": "shoplite-web", "scope": "orders:read orders:write", "exp": 1765630000 }
```

- **In Spring, each role has its own module**:
  - A **resource server** uses `oauth2ResourceServer(jwt(...))` (ShopLite's API), a **client** app uses `oauth2Login()` / `OAuth2AuthorizedClientManager`, and the **authorization server** is **Spring Authorization Server**, Keycloak, Okta, Auth0 or Entra ID.
  - ShopLite's `/api/auth/token` endpoint is a **simplified** stand-in for an authorization server; in production you'd use a real one.

- **Access token vs ID token**:
  - The **access token** is for the **API**: the client sends it as `Bearer` and **must not** read or rely on its contents.
  - The **ID token** is for the **client**: it proves who logged in (`sub`, `name`, `email`, `aud` = the client's ID) and must **never** be sent to an API as an access token.

- **Scopes vs roles/authorities**:
  - **Scopes** limit what the **client** may do for the user (consent), while **roles** say what the **user** may do.
  - Spring maps scopes to authorities with the **`SCOPE_`** prefix by default (`hasAuthority("SCOPE_orders:read")`), and the effective access is the overlap of both.

**Follow-ups:**

### Q: Is OAuth2 an authentication protocol?
- **No.**
  - OAuth2 is about **authorization**:
  - An access token says "this client may call this API".
  - It doesn't define who the user is or that they just logged in, and using plain OAuth2 for login caused real security bugs (tokens issued for one app accepted by another).

- **OIDC** fixes this with the **ID token**, whose `aud` is the client's own ID, plus `nonce` and `auth_time`, so "Log in with Google" is really **OIDC**.

---

### Q: Does OAuth2 require JWT?
- **No.**
  - The spec leaves the access token format open.
  - Many providers issue **opaque** access tokens that the resource server checks by calling the **introspection endpoint**, and Spring supports that with `oauth2ResourceServer(o -> o.opaqueToken(...))`.

- JWT access tokens are popular because the resource server can check them **locally** with the public key (from the **JWKS** endpoint), without a network call per request.

---

### Q: What is the discovery document?
- It's the JSON at **`/.well-known/openid-configuration`** on the authorization server.
  - It lists the **issuer**, the **authorization**, **token**, **userinfo** and **`jwks_uri`** endpoints, and the supported scopes and algorithms.

- Spring uses it when you set only **`issuer-uri`**: it finds all endpoints and keys automatically, so a resource server or client needs almost no configuration.

## Security 14 — Grant types: Authorization Code + PKCE, Client Credentials (service-to-service); deprecated flows

**Answer:**
- A **grant type** is the **way a client gets an access token** from the authorization server.
  - You pick it by asking two questions: **is a user involved**, and **can the client keep a secret**?

- **Authorization Code + PKCE** is the flow for any app with a **user** (server-side web app, SPA, mobile app).
  - The browser is **redirected** to the authorization server, the user logs in **there**, and the client gets back a short-lived **code**.
  - The client then swaps the code for tokens over a direct back-channel call, and **PKCE** proves it's the same client that started the flow.

- **Client Credentials** is for **service-to-service** calls with **no user**:
  - The service logs in as **itself** with its `client_id` and secret and gets a token for its own permissions.
  - The old **Implicit** and **Resource Owner Password** flows are **deprecated** and removed in **OAuth 2.1**.

**Key points:**
- **Authorization Code flow, step by step**:
  - The client redirects the browser to `/authorize`, the user logs in and **consents**, the authorization server redirects back with `?code=...&state=...`, and the client **POSTs** the code to `/token` to get the access, refresh and (with OIDC) ID tokens.
  - Tokens never appear in the browser URL, and the user's password is only ever typed on the authorization server's page.
```text
GET /authorize?response_type=code&client_id=shoplite-web&redirect_uri=https://shop/cb
    &scope=openid orders:read&state=xyz&code_challenge=E9Mel...&code_challenge_method=S256

POST /token   grant_type=authorization_code&code=SplxlOB...&redirect_uri=https://shop/cb
              &client_id=shoplite-web&code_verifier=dBjftJeZ4CVP...
```

- **PKCE (Proof Key for Code Exchange)**:
  - The client makes a random **`code_verifier`**, sends only its SHA-256 hash (**`code_challenge`**) in the redirect, and sends the original verifier when it swaps the code.
  - An attacker who **steals the code** (from a malicious app or a log) can't use it without the verifier.
  - OAuth 2.1 requires PKCE for **all** clients, not just mobile.
```text
code_verifier  = random 43–128 chars
code_challenge = BASE64URL(SHA256(code_verifier))     // method S256
```

- **Confidential vs public clients**:
  - A **confidential** client runs on a server and can keep a **client secret** (a Spring MVC app).
  - A **public** client (SPA, mobile app) ships its code to the user, so it **can't** keep a secret and relies on PKCE alone.
  - For SPAs, the recommended pattern is a **BFF (backend-for-frontend)**: a small server does the code flow and keeps the tokens, and the browser only gets a session cookie.

- **The `state` parameter** is a random value the client checks when the user is redirected back.
  - It stops **CSRF on the callback**: an attacker can't trick your browser into finishing a login with the attacker's code.
  - OIDC adds a **`nonce`** that is echoed in the ID token to stop replay.

- **Client Credentials in Spring**:
  - Register the client under `spring.security.oauth2.client`, and add **`OAuth2ClientHttpRequestInterceptor`** to a `RestClient`.
  - Spring fetches a token, **caches it**, and gets a new one when it expires, adding `Authorization: Bearer ...` to every call automatically.
```yaml
spring:
  security:
    oauth2:
      client:
        registration:
          inventory-service:
            provider: keycloak
            client-id: order-service
            client-secret: ${ORDER_SERVICE_SECRET}
            authorization-grant-type: client_credentials
            scope: inventory:read
        provider:
          keycloak:
            issuer-uri: http://localhost:9090/realms/shoplite
```
```java
@Bean
RestClient inventoryRestClient(RestClient.Builder builder, OAuth2AuthorizedClientManager clientManager) {
    OAuth2ClientHttpRequestInterceptor interceptor = new OAuth2ClientHttpRequestInterceptor(clientManager);
    interceptor.setClientRegistrationIdResolver(request -> "inventory-service");
    return builder.baseUrl("http://inventory-service").requestInterceptor(interceptor).build();
}
```

- **Other grants worth naming**:
  - The **Refresh Token** grant swaps a refresh token for a new access token.
  - The **Device Authorization** grant is for TVs and CLIs: the device shows a code and the user approves it on their phone.
  - **Token Exchange** lets a service swap a user's token for one aimed at a downstream service.

**Follow-ups:**

### Q: Why is the Implicit flow deprecated?
- Implicit returned the **access token directly in the redirect URL fragment** (`#access_token=...`).
  - It was designed for SPAs when browsers couldn't make cross-origin token calls.

- The token leaks through **browser history, the `Referer` header and malicious scripts**, and there is no refresh token or proof of who receives it.
  - Now that CORS works everywhere, SPAs use **Authorization Code + PKCE** (or a BFF) instead.

---

### Q: What's wrong with the Resource Owner Password Credentials grant?
- The **client app collects the user's username and password** and sends them to the token endpoint.
  - That defeats the whole point of OAuth2: the app sees the password, and **MFA, SSO and consent** can't work because the authorization server never shows its own login page.

- It's removed in OAuth 2.1.
  - Only the authorization server's own login page should ever see the password.

---

### Q: Client Credentials vs passing the user's token downstream — when do you use which?
- Use **Client Credentials** when the call is the **service's own job**, for example a nightly job syncing stock, and the downstream service should check the **service's** permissions.

- Use **token relay** (forward the user's access token) or **Token Exchange** when the downstream service must know **which user** the call is for, so it can apply that user's permissions.
  - Token Exchange is safer because each service gets a token with only the audience and scopes it needs.

---

### Q: Why exchange the code on the back channel instead of returning the token directly?
- The redirect goes through the **browser**, where URLs can leak.
  - The **code** is short-lived (often 30–60 s), **single-use**, and worthless without the client's secret or PKCE verifier.

- The real tokens travel only on the **direct HTTPS call** from the client to `/token`, which the browser and any attacker in it never see.

## Security 15 — oauth2Login vs oauth2ResourceServer vs Spring Authorization Server

**Answer:**
- They are the **three OAuth2 roles** Spring Security can play, and each is switched on differently.
  - **`oauth2Login()`** makes the app a **client** that logs users in through an external provider.
  - **`oauth2ResourceServer()`** makes the app an **API** that accepts bearer tokens.
  - **Spring Authorization Server** makes the app the **issuer** of tokens.

- `oauth2Login` is for apps with a **browser and a session**: it redirects to the provider, swaps the code for tokens, and keeps the logged-in user in the **HTTP session**.
  - `oauth2ResourceServer` is **stateless**: every request carries `Authorization: Bearer <token>`, and it only **validates** the token, never logs anyone in.

- Spring Authorization Server is a **separate project** (now part of Spring Security 7) that implements the `/oauth2/authorize`, `/oauth2/token` and JWKS endpoints.
  - You use it when you want to run **your own Keycloak-like server** instead of Keycloak, Okta or Auth0.

**Key points:**
- **Each role has its own starter.**
  - In Boot 4 they are `spring-boot-starter-security-oauth2-client`, `spring-boot-starter-security-oauth2-resource-server` and `spring-boot-starter-security-oauth2-authorization-server`.
  - Adding a starter plus a few properties is usually enough, because Boot auto-configures the filter chain.

- **`oauth2Login()` = client with a user login.**
  - It adds the filter that redirects to `/oauth2/authorize` and the filter that handles the callback at `/login/oauth2/code/{registrationId}`.
  - The result is an **`OidcUser`** in the session and an **`OAuth2AuthorizedClient`** holding the access token.
```java
http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
    .oauth2Login(Customizer.withDefaults());
```

- **`oauth2ResourceServer()` = API that checks tokens.**
  - It adds the **`BearerTokenAuthenticationFilter`**, which reads the bearer token, verifies its **signature, issuer and expiry** with the public keys from the JWKS endpoint, and turns the `scope` claim into `SCOPE_` authorities.
  - No session, no login page, and a missing token gives **401**, not a redirect.
```java
http.oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
```

- **The OAuth2 client without login.**
  - An app can be a client **without** `oauth2Login`, for example a backend calling another API with **Client Credentials**.
  - It only needs the client starter, a registration and `OAuth2ClientHttpRequestInterceptor` on its `RestClient`, so the token is fetched and attached automatically.

- **Spring Authorization Server.**
  - It issues **access tokens, refresh tokens and ID tokens**, shows the login and consent pages, and publishes the discovery document and JWKS.
  - In Boot 4 you can register clients purely in YAML under `spring.security.oauth2.authorizationserver.client.*`.
  - In production, clients live in a database (`JdbcRegisteredClientRepository`) and the **signing key** is loaded from a keystore instead of being generated at startup.

- **One app can combine roles.**
  - A **BFF** uses `oauth2Login` for the browser and then calls APIs with the user's token.
  - An authorization server often also has `oauth2ResourceServer` to protect its own `/userinfo` endpoint.
  - When roles mix, use **separate `SecurityFilterChain` beans** with `securityMatcher` and `@Order`.

**Follow-ups:**

### Q: ShopLite issues its own JWTs from `/api/auth/token` — is that an authorization server?
- Not in the OAuth2 sense.
  - ShopLite's endpoint is a simple **login endpoint that signs a JWT**, and its API is a **resource server** that validates that JWT with `oauth2ResourceServer().jwt()`.

- It has no `/authorize` redirect, no consent, no client registrations and no discovery document.
  - That's fine for **one app with its own users**, but once several apps or third parties need tokens, you move to a real authorization server such as **Spring Authorization Server or Keycloak**.

---

### Q: Why does `oauth2Login` keep a session while a resource server is stateless?
- `oauth2Login` serves a **browser**, which can't attach a bearer token to every page request.
  - So after login the user is remembered by a **session cookie**, and the tokens stay **on the server**, never in the browser.

- A resource server is called by **other programs** that send the token on every request.
  - Every request is authenticated on its own, so there is nothing to remember and no session is needed, which also makes it easy to **scale out**.

---

### Q: When would you build your own authorization server instead of using Keycloak or Okta?
- Use **Keycloak, Okta or Auth0** by default: they come with user management, MFA, social login and an admin UI, and they are battle-tested.
  - Running your own token server means owning its **security, key rotation and uptime**.

- Choose **Spring Authorization Server** when you need **deep customization** in Java, such as custom grant types, custom claims from your own database, or tight integration with an existing user store.
  - It's a framework, not a product, so you build the screens and admin yourself.

## Security 16 — CSRF — when to disable, when not to

**Answer:**
- **CSRF (Cross-Site Request Forgery)** is an attack where a malicious site makes the victim's browser send a request to your app, and the browser **automatically attaches the victim's cookies**.
  - The app sees a valid session and performs the action, for example changing an email or placing an order, even though the user never meant to.

- Spring Security defends against it with a **CSRF token**: a random secret tied to the session that must be sent with every **state-changing request** (`POST`, `PUT`, `PATCH`, `DELETE`).
  - The evil site can make the browser send cookies, but it **can't read** the token, so its forged request is rejected with **403**.

- **Keep CSRF on** whenever the browser authenticates **automatically**, meaning session cookies, Basic auth remembered by the browser, or a JWT stored in a cookie.
  - **Disable it** only for **stateless APIs** where the client sends the token explicitly in the `Authorization: Bearer` header, because a forged request from another site can't add that header.

**Key points:**
- **Why cookies are the problem.**
  - The browser attaches cookies to every request **to that domain**, no matter which page started it.
  - A hidden form on `evil.com` that posts to `shoplite.com/admin/...` arrives with the admin's session cookie.
```html
<!-- on evil.com: submits itself as soon as the admin opens the page -->
<form action="https://shoplite.com/admin/session/timeout" method="post">
  <input type="hidden" name="minutes" value="600">
</form>
<script>document.forms[0].submit()</script>
```

- **CSRF is on by default** in Spring Security.
  - `CsrfFilter` checks every request except `GET`, `HEAD`, `TRACE` and `OPTIONS`, which is why **GET endpoints must never change state**.
  - The token is stored in the **session** by default (`HttpSessionCsrfTokenRepository`) and is expected in the `X-CSRF-TOKEN` header or the `_csrf` form field.

- **Disable it per chain, not globally.**
  - A stateless JWT chain can turn it off, while a session-based admin chain in the same app keeps it on.
```java
// /api/** : JWT in the Authorization header -> nothing for an attacker to ride on
http.securityMatcher("/api/**")
    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
    .csrf(AbstractHttpConfigurer::disable);

// /admin/** : session cookie -> CSRF stays on (default)
http.securityMatcher("/admin/**", "/login", "/logout").formLogin(Customizer.withDefaults());
```

- **How the client gets the token.**
  - Server-rendered forms (Thymeleaf, the default login page) get a hidden `_csrf` field automatically.
  - A JavaScript client either asks an endpoint that returns the `CsrfToken`, or reads it from a cookie.
```java
@GetMapping("/admin/csrf")
CsrfToken csrf(CsrfToken token) { return token; }   // { headerName, parameterName, token }
```

- **SPAs with session cookies use `csrf.spa()`** (Spring Security 6.4+).
  - It stores the token in an `XSRF-TOKEN` cookie that JavaScript **can read**, and the SPA copies it into the `X-XSRF-TOKEN` header.
  - An evil site can't read your cookies, so it can't copy the value.
```java
http.csrf(csrf -> csrf.spa());
```

- **The token looks different on every request.**
  - Since Spring Security 6, Spring mixes the real token with fresh random bytes each time it hands it out, so the value changes while the secret behind it stays the same.
  - Any of these values is accepted.
  - This blocks the **BREACH** attack, which can guess a secret that appears **unchanged** in many compressed HTTPS responses.

**Follow-ups:**

### Q: Why doesn't a JWT in the Authorization header need CSRF protection?
- CSRF works because the browser adds **cookies on its own**.
  - The `Authorization` header is **never added automatically**: your own JavaScript must set it, and scripts on `evil.com` can't read your token or send cross-site requests with custom headers unless CORS allows it.

- The catch is **where the JWT lives**.
  - If you put the JWT in a **cookie** to protect it from XSS, the browser sends it automatically again, and you need CSRF protection (or `SameSite`) back.

---

### Q: Doesn't the SameSite cookie attribute make CSRF tokens unnecessary?
- **`SameSite=Lax`** (the default in modern browsers) stops cookies on cross-site `POST` requests, which blocks the classic forged form.
  - **`SameSite=Strict`** blocks them on all cross-site requests, including links.

- It's a strong **second layer**, not a replacement.
  - Older browsers, `GET` endpoints that change state, and attacks from a **sibling subdomain** (which counts as the same site) still get through, so Spring keeps the token as the main defense.

---

### Q: Does CORS protect against CSRF?
- No.
  - **CORS controls whether a script on another site can read the response**, but a plain HTML form `POST` is sent without any CORS check, and the damage is done when the server **executes** the request.

- CORS only helps indirectly: a cross-site request with a **custom header or JSON content type** needs a preflight, which your CORS config can refuse.
  - That's one reason header-based APIs are safe, but it's not a CSRF defense on its own.

---

### Q: Why do you get 403 on POST in a new Spring Boot app even though you are logged in?
- CSRF is **on by default**, so any `POST`, `PUT` or `DELETE` without a valid token is rejected with **403 Forbidden**, even for an authenticated user.
  - This often surprises people testing with Postman or curl.

- The fix depends on the app: send the token (header or `_csrf` field) if it's a **session-based** app, or disable CSRF on that chain if it's a **stateless bearer-token API**.
  - Never disable it just to make Postman work.

## Security 17 — CORS in Spring Security

**Answer:**
- **CORS (Cross-Origin Resource Sharing)** is how a server tells the **browser** which other origins may call it from JavaScript.
  - An **origin** is scheme + host + port, so a React app on `http://localhost:5173` calling the API on `http://localhost:8080` is **cross-origin**, and by default the browser's **same-origin policy** blocks the script from reading the response.

- The server opts in with response headers like **`Access-Control-Allow-Origin`**.
  - For "non-simple" requests (an `Authorization` header, JSON body, or `PUT`/`DELETE`), the browser first sends a **preflight** `OPTIONS` request asking "may I?", and only sends the real request if the answer allows it.

- In Spring Security you enable it with **`http.cors(...)`** and a **`CorsConfigurationSource`** bean.
  - It must be handled **in the security filter chain**, because the preflight carries **no credentials**: without `.cors()`, Spring Security answers it with **401** and the browser blocks the real call.

**Key points:**
- **CORS is enforced by the browser, not the server.**
  - The server only sends headers; the browser decides whether the script may see the response.
  - Postman, curl and other servers ignore CORS completely, so **CORS is not an access-control mechanism** — authentication and authorization still protect the API.

- **Configure it once as a bean, driven by properties.**
  - `.cors(Customizer.withDefaults())` picks up the bean named **`corsConfigurationSource`**, and `CorsFilter` runs before authentication, so it can answer preflights.
```java
@Bean
CorsConfigurationSource corsConfigurationSource(CorsProperties props) {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(props.allowedOrigins());          // e.g. http://localhost:5173
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
    config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
    config.setMaxAge(Duration.ofHours(1));                      // browser caches the preflight
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    return source;
}

http.securityMatcher("/api/**").cors(Customizer.withDefaults());
```

- **Simple vs preflighted requests.**
  - A `GET` with no custom headers goes straight through, and the browser just checks `Access-Control-Allow-Origin` on the response.
  - Anything with `Authorization`, `Content-Type: application/json` or a method like `DELETE` triggers a **preflight** first, which `setMaxAge` lets the browser cache.

- **Credentials and wildcards don't mix.**
  - `allowCredentials(true)` lets the browser send **cookies** cross-origin, and then the origin **must be explicit**, never `*`.
  - For a bearer-token API, keep `allowCredentials` **false**: the token is sent in a header the script adds itself, so no cookies are needed.

- **Expose response headers the frontend needs.**
  - By default a script can only read a few "safe" response headers.
  - Headers like `Location` (after `201 Created`) or `Retry-After` (after `429`) must be listed with **`setExposedHeaders`**.

- **Spring MVC's `@CrossOrigin` and `WebMvcConfigurer.addCorsMappings` also exist**, but with Spring Security they run **after** the security filters.
  - A preflight to a protected URL is rejected with 401 before MVC sees it, so with Spring Security configure CORS in the **filter chain**.

**Follow-ups:**

### Q: Why does my request work in Postman but fail in the browser with a CORS error?
- Postman isn't a browser and **doesn't enforce the same-origin policy**, so it never sends a preflight or checks CORS headers.
  - The browser does, and blocks the response if the server's headers don't allow the page's origin.

- The usual causes are a missing **`.cors()`** in the security chain (preflight gets 401), the frontend's origin not being in **`allowedOrigins`** (check the exact port and `http` vs `https`), or a request header like `Authorization` missing from **`allowedHeaders`**.

---

### Q: Is `allowedOrigins("*")` safe?
- For a **public, read-only API** without cookies it's acceptable, because any site may read public data anyway.
  - For anything with user data, list the **exact frontend origins** per environment, so only your own frontends can call it from a browser.

- With `allowCredentials(true)`, `*` isn't even allowed.
  - If you need patterns like `https://*.shoplite.com`, use **`setAllowedOriginPatterns`**, but be careful: a wildcard subdomain trusts every subdomain, including forgotten ones.

---

### Q: How are CORS and CSRF related?
- They solve **different problems**.
  - **CORS** decides whether a script on another origin may **read** the response; **CSRF** is about another site making the browser **send** a request with the user's cookies.

- A strict CORS config **doesn't stop CSRF**, because a plain HTML form post needs no CORS permission.
  - And a loose CORS config with `allowCredentials(true)` makes CSRF **worse**, because the attacker's script can then read the CSRF token from your API.

---

### Q: How does the browser send the bearer token, and what other ways can it send credentials?
- The browser **never adds a bearer token by itself**.
  - The SPA gets `access_token` from the login response, stores it, and **its own JavaScript** puts it in the `Authorization: Bearer ...` header on every call, usually once in an **axios/fetch interceptor**.
  - Spring's `BearerTokenAuthenticationFilter` reads that header.
```js
fetch('http://localhost:8080/api/orders', {
  headers: { Authorization: 'Bearer ' + accessToken }
});
```

- Request headers come in two kinds.
  - The browser adds **`Host`, `Origin`, `Referer`, `User-Agent` and `Cookie` automatically**, and JavaScript can't set or change these ("forbidden headers").
  - **`Authorization`, `Content-Type` and custom headers** are set by your code, and on a cross-origin call they trigger a **CORS preflight**.
  - That split is why **cookies need CSRF protection and bearer headers don't**.

- Where the SPA keeps the token is a trade-off.
  - **In memory** is safest but is lost on reload, so the SPA refreshes it.
  - **`localStorage`** survives reloads but **any script can read it**, so an XSS bug can steal it.
  - An **`HttpOnly` cookie** hides it from scripts, but the browser then sends it automatically, so **CSRF protection is needed again**.

- **Other ways to send credentials:**
  - **Session cookie** (`Cookie: JSESSIONID=...`) is sent automatically. It's used by classic web apps and BFFs, and needs CSRF protection.
  - **HTTP Basic** (`Authorization: Basic ...`): after a `401` with `WWW-Authenticate: Basic`, the browser shows a popup, then **remembers and resends** the credentials, so it also needs CSRF protection.
  - **Query parameter** (`?access_token=...`) is allowed by RFC 6750 but **discouraged**, because URLs leak into logs, history and `Referer`. It's mainly used for **WebSocket/SSE**, where browser APIs can't set headers.
  - **Form body** (`access_token=...` in a form-encoded POST) is rarely used.
  - **Client certificate (mTLS)** is presented during the TLS handshake, not in a header. It's used in banking and internal tools.

- Spring's **`DefaultBearerTokenResolver`** reads **only the `Authorization` header** by default.
  - Reading the token from a query parameter or form body must be switched on with `setAllowUriQueryParameter(true)` or `setAllowFormEncodedBodyParameter(true)`.

## Security 18 — REST API security best practices (incl. brute-force protection, rate limiting)

**Answer:**
- Secure a REST API in **layers**: **HTTPS everywhere**, **stateless authentication** with short-lived tokens, **authorization on every endpoint** (deny by default, least privilege), **input validation**, and **error responses that leak nothing** (no stack traces, no "user not found" vs "wrong password").

- Protect the login against **brute force** in two ways.
  - **Account lockout** locks one user after N failed passwords for a while, which stops guessing one account.
  - **Rate limiting** caps how many requests one **client (IP or API key)** may send per minute, which stops one attacker from trying many accounts or flooding the API.

- Rate limiting is usually done with the **token bucket** algorithm (in Java, **Bucket4j**): each client has a bucket of N tokens that refills over time, each request takes one, and an empty bucket means **429 Too Many Requests** with a `Retry-After` header.
  - In production it often runs at the **API gateway**, with a **shared store like Redis** so all instances count together.

**Key points:**
- **Transport and tokens.**
  - Use **HTTPS + HSTS** so credentials and tokens are never readable on the network.
  - Keep access tokens **short-lived** (minutes) with **rotating refresh tokens**, validate `iss`, `aud` and `exp`, and never put tokens in URLs.

- **Authorization.**
  - Make the default **deny** (`anyRequest().denyAll()` or `.authenticated()`), check **permissions** with `@PreAuthorize` on service methods, and check **ownership** ("is this order yours?") so users can't read other users' data by changing an ID (**IDOR**, the top API risk in OWASP).

- **Input and output.**
  - Validate every request body with **Bean Validation** and limit sizes (page size, body size).
  - Return **DTOs**, never entities, so internal fields (password hashes, internal flags) are never exposed.
  - Use **ProblemDetail** for errors, with no stack traces or SQL messages.

- **Account lockout via authentication events.**
  - Spring publishes **`AuthenticationFailureBadCredentialsEvent`** and **`AuthenticationSuccessEvent`** for every username/password login.
  - A listener counts failures per user and sets **`locked_until`**; `UserDetails.accountLocked(true)` then makes Spring reject the login **before** checking the password.
```java
@EventListener
@Transactional
public void onFailure(AuthenticationFailureBadCredentialsEvent event) {
    users.findForUpdateByUsername(event.getAuthentication().getName())
         .ifPresent(user -> user.registerFailedLogin(clock.instant(), 5, Duration.ofMinutes(15)));
}
```

- **Rate limiting with Bucket4j** in a filter placed **before authentication**, so a blocked request never costs a BCrypt check or a DB query.
  - One bucket per client IP, kept in a **Caffeine cache** with expiry so idle clients don't leak memory.
```java
Bucket bucket = Bucket.builder()
        .addLimit(Bandwidth.builder().capacity(10).refillGreedy(10, Duration.ofMinutes(1)).build())
        .build();
ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
if (!probe.isConsumed()) {
    response.setHeader("Retry-After", String.valueOf(Math.ceilDiv(probe.getNanosToWaitForRefill(), 1_000_000_000L)));
    response.setStatus(429);
}
```

- **Operational basics.**
  - Keep **secrets** out of Git (env vars, Vault, Kubernetes secrets).
  - Keep Spring Security's **default headers** (`X-Content-Type-Options`, `X-Frame-Options`, `Cache-Control`).
  - Lock down **Actuator** endpoints.
  - **Log security events** (failed logins, lockouts, 403s), but never passwords or tokens.
  - Keep dependencies patched.

**Follow-ups:**

### Q: Account lockout vs rate limiting — why do you need both?
- **Lockout** protects **one account**:
  - After 5 wrong passwords for `admin`, `admin` is locked for 15 minutes, whoever is guessing.
  - But an attacker can try **one password against thousands of accounts** ("password spraying") and never trigger a lockout.

- **Rate limiting** protects **the endpoint per client**:
  - One IP may only make, say, 10 login attempts a minute, whatever the usernames are.
  - The two together slow down both kinds of attack.
  - Lockout also has a downside: an attacker can **lock real users out** on purpose, so keep lock durations short and add rate limiting or a CAPTCHA.

---

### Q: Why should a locked account and a wrong password return the same response?
- If the API says "account locked" or "user not found", an attacker learns **which usernames exist** (**user enumeration**) and can target them.
  - So the login answers a generic **401** in every failure case.

- Spring already does this: `DaoAuthenticationProvider` turns "user not found" into `BadCredentialsException`, and HTTP Basic returns the same 401 for a locked account.
  - The real reason goes to the **server log**, where support staff can see it.

---

### Q: How do you rate-limit when the app runs on several instances?
- An in-memory bucket counts **per instance**, so with 3 instances the real limit is 3× higher, and it resets when an instance restarts.
  - For a shared limit, keep the buckets in **Redis** (Bucket4j has a Redis `ProxyManager` using Lettuce or Redisson), so every instance consumes from the same bucket.

- Often the limit lives **in front of the app** instead: an **API gateway** (Spring Cloud Gateway's `RequestRateLimiter` with Redis, Kong, NGINX, AWS API Gateway) or a WAF.
  - The app keeps its own limit on sensitive endpoints like login as a second layer.

---

### Q: How do you get the real client IP behind a load balancer?
- Behind a proxy, `request.getRemoteAddr()` returns the **proxy's IP**, so every user would share one bucket.
  - The proxy passes the original IP in **`X-Forwarded-For`**.

- Don't read that header yourself, because a client can fake it.
  - Set **`server.forward-headers-strategy: native`** (or `framework`) and configure which proxies are trusted; then `getRemoteAddr()` returns the real client IP only when the header came from a trusted proxy.
