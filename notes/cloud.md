# Spring Cloud — Notes

## Cloud 1 — Retired Netflix stack and replacements (Hystrix → Resilience4j, Ribbon → LoadBalancer, Zuul → Gateway, Sleuth → Micrometer Tracing); release trains and Boot compatibility

**Answer:**
- The first generation of Spring Cloud was built on **Netflix OSS** libraries: **Hystrix** for circuit breakers, **Ribbon** for client-side load balancing, **Zuul** as the API gateway and **Eureka** for discovery.
  - Netflix stopped developing most of them, so Spring put them into **maintenance mode** in 2018 and **removed** Hystrix, Ribbon and Zuul in the **2020.0** release train.
  - Only **Eureka** is still supported.

- Each one has a current replacement.
  - Hystrix became **Resilience4j**, Ribbon became **Spring Cloud LoadBalancer**, Zuul became **Spring Cloud Gateway**, and **Sleuth** (tracing) became **Micrometer Tracing**, which is part of Boot 3+ itself.
  - If an interviewer mentions `@HystrixCommand` or `@EnableZuulProxy`, the right answer is that these no longer exist in current Spring.

- Spring Cloud is a set of projects released together as a **release train** (for example `2026.0.1`), and each train works with **one specific Spring Boot line**.
  - You import the **`spring-cloud-dependencies` BOM** once, and it picks matching versions for every Spring Cloud starter.
  - In ShopLite, the `shoplite-ms` parent pom imports train `2026.0.1` for Boot `4.2.1`.

**Key points:**
- **Hystrix → Resilience4j:**
  - Hystrix ran every call in its own thread pool and was heavy to configure.
  - **Resilience4j** is a small, functional library with separate modules (circuit breaker, retry, rate limiter, bulkhead, time limiter) that you combine with annotations.
  - ShopLite uses it directly on the order → product call (MS 10).
```java
@Retry(name = "productService")
@CircuitBreaker(name = "productService", fallbackMethod = "reserveWhenCircuitOpen")
public List<ReservedProduct> reserve(List<StockReservationRequest.Line> lines) { ... }
```

- **Ribbon → Spring Cloud LoadBalancer:**
  - A **client-side load balancer** picks one instance of a service from the list it gets from discovery, using **round robin** by default.
  - You enable it by marking a `RestClient.Builder` as **`@LoadBalanced`**, or for HTTP interface clients by setting the group's base URL to **`lb://<service-name>`**, and then calling the service by its **name** instead of host and port (ShopLite M7 uses `lb://product-service`).
```java
@Bean
@LoadBalanced
RestClient.Builder restClientBuilder() {
    return RestClient.builder();   // base URL becomes http://product-service
}
```

- **Zuul → Spring Cloud Gateway:**
  - Zuul 1 was blocking, with one thread per request.
  - **Spring Cloud Gateway** comes in two flavours: a **reactive** one on WebFlux and Netty, and a **Server MVC** one on normal servlets and virtual threads.
  - Both use **routes**, **predicates** (which requests match) and **filters** (what to change), configured in YAML (Cloud 4).

- **Sleuth → Micrometer Tracing:**
  - Sleuth added trace and span IDs to logs and calls in Spring Cloud.
  - Since Boot 3, **Micrometer Tracing** does the same as part of Boot's **observability** support, and sends traces to **Zipkin** or **OpenTelemetry** (Cloud 6).
  - Sleuth does not work with Boot 3+.

- **Release trains and the BOM:**
  - Older trains had London Underground names (Hoxton, Greenwich and so on), and since 2020 they use **calendar versions** like `2025.1` or `2026.0`.
  - You never set versions on Spring Cloud starters yourself: the BOM does it.
```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.springframework.cloud</groupId>
      <artifactId>spring-cloud-dependencies</artifactId>
      <version>${spring-cloud.version}</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

- **Compatibility check at startup:**
  - Spring Cloud has a **compatibility verifier**.
  - If the Boot version doesn't match the train, the app **fails at startup** with a message saying the Boot version isn't compatible with this release train.
  - You fix it by upgrading Boot and the train **together**, using the compatibility table on the Spring Cloud project page.

**Follow-ups:**

### Q: Why did Spring move away from the Netflix libraries?
- Netflix itself stopped active development of **Hystrix**, **Ribbon** and **Zuul 1**, so they received no new features and only few fixes.
  - Spring could not build on libraries that were no longer moving forward.

- The replacements also fit modern Spring better.
  - Resilience4j is lighter than Hystrix, Gateway is non-blocking or runs on virtual threads, and Micrometer Tracing is built into Boot instead of being a separate Spring Cloud project.

---

### Q: Is Eureka retired too?
- No.
  - **Eureka** is the one Netflix project that is still supported, as **`spring-cloud-starter-netflix-eureka-server`** and **`-client`**.
  - It works well and is simple, so many companies still use it.

- On **Kubernetes**, many teams don't need Eureka at all, because Kubernetes **Services** and DNS already do discovery and load balancing (Cloud 7).

---

### Q: How do you choose the Spring Cloud version for a project?
- First choose the **Spring Boot** version, then look up the **matching release train** in the compatibility table on spring.io, and set it as the BOM version.
  - A new project from **start.spring.io** gets the right pair automatically when you add a Spring Cloud dependency.

- When you upgrade Boot to a new minor or major version, you usually have to upgrade the Spring Cloud train at the same time, otherwise the compatibility verifier stops the app at startup.

---

### Q: What replaced Feign?
- **Spring Cloud OpenFeign** still exists, but it is now **feature-complete** and in maintenance mode.
  - For new code, Spring recommends the **HTTP interface clients** (`@HttpExchange`) that are built into Spring Framework itself, which ShopLite uses for order → product (Cloud 5).

## Cloud 2 — Config Server, @RefreshScope, Spring Cloud Bus; externalized config and 12-factor app

**Answer:**
- **Externalized config** means the settings that change between environments (URLs, passwords, limits, log levels) live **outside the jar**, so the **same artifact** runs in dev, test and prod.
  - This is factor III of the **12-factor app**: "store config in the environment", never in code.

- **Spring Cloud Config Server** is a small app that keeps the configuration of **all services in one place**, usually a **Git repository**, and serves it over HTTP.
  - Each service asks for it at startup with **`spring.config.import: configserver:...`**, using its **`spring.application.name`** to get its own file.
  - In ShopLite, `config-server` (8888) serves `config-repo/`, and the services keep only their port, name and the import locally.

- **`@RefreshScope`** lets a bean pick up changed config **without a restart**:
  - After `POST /actuator/refresh`, the bean is recreated with the new values on its next use.
  - **Spring Cloud Bus** spreads that refresh to **every instance** through a message broker (RabbitMQ or Kafka), so you don't have to call each instance yourself.

**Key points:**
- **Which files a service gets:**
  - Config Server merges **`application.yaml`** (shared by every service), **`{application}.yaml`** (one service) and **`{application}-{profile}.yaml`** (one service in one profile).
  - The more specific file wins.
  - In ShopLite, the probe groups and graceful shutdown live once in the shared file, and `order-service.yaml` holds order-service's datasource and Resilience4j.
```text
GET /order-service/default  ->  order-service.yaml  +  application.yaml
GET /order-service/prod     ->  order-service-prod.yaml  +  order-service.yaml  +  application.yaml
```

- **The client side:**
  - The service adds `spring-cloud-starter-config` and imports the server.
  - Without the **`optional:`** prefix, the service **refuses to start** when Config Server can't be reached (`ConfigClientFailFastException`), which is safer than starting with missing settings.
  - The old **`bootstrap.yml`** approach is gone: `spring.config.import` replaced it.
```yaml
spring:
  application:
    name: order-service
  config:
    import: "configserver:http://localhost:8888"
```

- **Backends:**
  - **Git** is the normal production choice, because every config change gets a **commit, a review and a rollback**, and the **label** in the URL picks a branch or tag.
  - The **native** profile serves a plain folder, which is handy for local development (ShopLite uses it).
  - **Vault** is the usual backend for secrets.

- **`@RefreshScope` in action:**
  - The bean is created lazily behind a proxy.
  - On refresh, Spring **throws the bean away**, and the next call builds a new one with the new values.
  - In ShopLite, `FakePaymentGateway` reads its decline limit this way, so lowering the limit in `config-repo/` and calling refresh changes it for the next order.
```java
@Service
@RefreshScope
public class FakePaymentGateway implements PaymentGateway {
    public FakePaymentGateway(@Value("${shoplite.payment.sandbox.decline-above}") BigDecimal declineAbove) { ... }
}
```

- **What refresh does:**
  - `POST /actuator/refresh` reloads the config, answers with the **list of keys that changed**, rebuilds `@RefreshScope` beans, rebinds **mutable (setter-based) `@ConfigurationProperties`** beans and applies new **`logging.level.*`** values.
  - It refreshes **only the instance you call**.
  - **Spring Cloud Bus** fixes that: one `POST /actuator/busrefresh` puts a message on the broker, and every instance refreshes itself.

- **Secrets don't belong in Git as plain text.**
  - Config Server can store **encrypted values** (`{cipher}...`) that it decrypts before serving, or read them from **Vault**.
  - On Kubernetes, passwords usually come from **Secrets** as environment variables, which also override anything from Config Server.

**Follow-ups:**

### Q: What happens if Config Server goes down?
- **Running services keep working** with the config they already loaded.
  - A refresh during the outage simply changes nothing.

- **New instances can't start**, because they can't fetch their config, and that's on purpose when the import isn't `optional:`.
  - So in production you run **at least two** Config Server instances behind a load balancer, and clients can be configured to **retry** at startup.

---

### Q: What can't @RefreshScope change at runtime?
- Anything that was **used once at startup** keeps its old value, for example `server.port`, the size of an already created connection pool, or the security filter chain.
  - Those changes still need a **restart**.

- It also only affects beans that are in refresh scope or are **mutable** `@ConfigurationProperties` classes with setters.
  - A plain `@Value` field in a normal singleton keeps the value it got at startup.

- **Records are not refreshed.**
  - A `@ConfigurationProperties` **record** is bound once through its constructor, so refresh reports the key as changed but the record keeps the old value.
  - You can't fix that with `@RefreshScope` either: a record is `final`, so Spring can't create the proxy subclass, and the app fails at startup.

---

### Q: Do the local application.yaml values or the Config Server values win?
- By default, **Config Server wins**: its property sources come before the service's own `application.yaml`.
  - That's on purpose, so operations can change a value centrally without rebuilding the service.

- **Environment variables** and command-line arguments still win over both, which is how a single instance can be overridden in an emergency.

---

### Q: Do you still need Config Server on Kubernetes?
- Often not.
  - Kubernetes **ConfigMaps** and **Secrets** give each pod its config as files or environment variables, and Spring Boot reads them without any Spring Cloud dependency (Cloud 7).

- Config Server is still useful when you want **Git history** for config, **one place for many environments**, or the same setup outside Kubernetes.

## Cloud 3 — Service discovery — client-side vs server-side; Eureka (registration, heartbeats, self-preservation) + Spring Cloud LoadBalancer

**Answer:**
- **Service discovery** lets services find each other **by name** instead of a fixed host and port.
  - Instances come and go all the time, through scaling, restarts and new containers with new addresses, so a hard-coded URL like `http://localhost:9001` breaks as soon as there is a second instance or the first one moves.

- With **client-side discovery**, the caller asks a **registry** for the list of instances and **picks one itself**: this is Eureka plus Spring Cloud LoadBalancer.
  - With **server-side discovery**, the caller sends every request to **one fixed address**, such as a Kubernetes Service or a cloud load balancer, and that component picks the instance.

- In ShopLite, `discovery-server` (Eureka, 8761) is the registry.
  - Every service **registers** itself at startup, and order-service calls **`lb://product-service`**, so each call goes to one of the registered product-service instances, **round robin**.

**Key points:**
- **Registration and heartbeats:**
  - At startup an instance **registers** its name, host and port.
  - Then it sends a **heartbeat** (a "renew") every **30 seconds**.
  - If Eureka gets no heartbeat for **90 seconds**, it **evicts** the instance.
  - On a graceful shutdown, the instance **deregisters** right away.
  - ShopLite uses 5 s and 15 s locally, so changes show up quickly.
```yaml
eureka:
  client:
    service-url:
      defaultZone: http://eureka-client:eureka-pass@localhost:8761/eureka/
  instance:
    lease-renewal-interval-in-seconds: 5
    lease-expiration-duration-in-seconds: 15
```

- **Spring Cloud LoadBalancer** is the client-side load balancer that replaced Ribbon.
  - It keeps a **cached list** of instances from Eureka and picks one per call, round robin by default.
  - For an HTTP interface client, the group's base URL **`lb://product-service`** switches it on, with no Java code.
  - For a plain `RestClient`, you mark the builder **`@LoadBalanced`**.
```yaml
spring:
  http:
    serviceclient:
      product-service:
        base-url: lb://product-service
```

- **Everything is cached, so the list can be stale.**
  - The client refreshes its registry copy every 30 s, the Eureka server caches its answers for 30 s, and LoadBalancer caches its list for 35 s.
  - A **crashed** instance can therefore still be picked for a while.
  - That's why discovery goes together with a **retry on connect failures** (the next attempt picks another instance) and a **circuit breaker**.

- **Self-preservation:**
  - If Eureka suddenly receives far fewer heartbeats than expected (below **85%**), it assumes a **network problem** between itself and the instances, not that they all died.
  - It then **stops evicting** anyone, and the dashboard shows a red "EMERGENCY" warning.
  - That keeps healthy instances in the registry during a network split, at the cost of sometimes keeping dead ones.

- **No instance at all:**
  - If nothing is registered under the name, LoadBalancer throws `IllegalStateException: No instances available for product-service`.
  - Map that like any other "service unavailable" error.
  - In ShopLite, it becomes the catalog's **503**, and the circuit breaker counts it.

- **Eureka favours availability (AP in CAP).**
  - Several Eureka servers replicate to each other as peers, and each one answers from its own copy, even if that copy is a little out of date.
  - In production you run **two or three** Eureka servers, and clients list all of them in `defaultZone`.

**Follow-ups:**

### Q: What happens when an instance crashes without deregistering?
- Eureka keeps it until its **lease expires** (90 s by default), and clients keep it in their caches a little longer.
  - During that time, some calls go to the dead instance and **fail on connect**.

- A **retry** that only fires on connect failures sends the request to **another instance**, so callers just see a slower response.
  - In ShopLite, with one of two product instances killed, every order still succeeded, each taking about 2.3 s.

---

### Q: What happens if Eureka itself goes down?
- Clients keep using their **last cached registry**, so calls between already-known instances keep working.
  - New instances can't register, and nobody learns about changes until Eureka is back.

- That's why production runs **several Eureka servers** that replicate to each other.

---

### Q: Client-side or server-side discovery — which would you choose?
- **Client-side** (Eureka + LoadBalancer) gives the caller control over the choice, with retries on another instance, zones and custom rules.
  - It needs a discovery library in every service, though.

- **Server-side** keeps the services simple and works for any language.
  - On **Kubernetes**, Services and DNS already do this, so most teams there drop Eureka (Cloud 7).

---

### Q: Why disable self-preservation in local development?
- With only a few instances, stopping one already drops the heartbeats below the 85% threshold.
  - Eureka would then stop evicting and keep dead instances forever, which is confusing while you test.

- In **production** you leave it **on**, because a network split is exactly the case it protects against.

## Cloud 4 — Spring Cloud Gateway — routes, predicates, filters, rate limiting, auth; API Gateway vs Backend-for-Frontend

**Answer:**
- An **API gateway** is the **single entry point** for all clients.
  - Clients call one address, and the gateway forwards each request to the right service, so they never need to know how many services there are or where they run.

- **Spring Cloud Gateway** builds this from **routes**.
  - A route has an **id**, a target **uri**, **predicates** that decide which requests it matches, and **filters** that change the request or response on the way through.
  - Cross-cutting work, like **checking the token**, **rate limiting** and adding a **request id**, happens once at the edge instead of in every service.

- In ShopLite, the `gateway` (8080) routes `/api/auth/**` to auth-service, `/api/products/**` to product-service and `/api/orders/**` to order-service, all through **`lb://`** names from Eureka.
  - It validates the JWT and limits requests per user with Redis.
  - Each service still checks its **own** fine-grained permissions.

**Key points:**
- **Two flavours, new names:**
  - The classic gateway is **reactive** (WebFlux on Netty), and there is also a **Server WebMVC** version for servlet stacks.
  - Since Spring Cloud **2025.0**, the starter is **`spring-cloud-starter-gateway-server-webflux`** and properties live under **`spring.cloud.gateway.server.webflux`**.
  - The old `spring-cloud-starter-gateway` and `spring.cloud.gateway.routes` prefix are gone, and **Zuul** (Netflix) was retired years ago.

- **Routes and predicates:**
  - A **predicate** is a condition on the request, such as `Path`, `Method`, `Header`, `Host`, `Query` or `After`.
  - All predicates of a route must match, and the first matching route wins, so a **more specific route needs a lower `order`**.
  - In ShopLite, `/api/products/*/sales` lives in order-service, so its route must come before the general products route.
```yaml
routes:
  - id: product-sales
    uri: lb://order-service
    order: -1
    predicates:
      - Path=/api/products/*/sales
  - id: products
    uri: lb://product-service
    predicates:
      - Path=/api/products/**
```

- **Filters:**
  - A **route filter** (`GatewayFilter`) applies to one route, for example `RequestRateLimiter`, `RewritePath`, `AddRequestHeader`, `Retry` or `CircuitBreaker`.
  - A **global filter** (`GlobalFilter`) applies to every route.
  - Each filter has a **"pre"** part that runs before the call to the service and a **"post"** part that runs after the response comes back.
```java
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    // pre: add X-Request-Id to the request
    return chain.filter(mutatedExchange)
            .doFinally(s -> log.info("status={}", exchange.getResponse().getStatusCode())); // post
}
```

- **GlobalFilter vs WebFilter:**
  - A `GlobalFilter` only runs for requests that **matched a route**, and only after Spring Security let them through.
  - So a request rejected with **401/403** never reaches it.
  - Anything that must see **every** request, like a request id or an access log, is a plain **`WebFilter`** that runs before security.

- **A header-timing gotcha:**
  - The gateway copies the service's response headers onto its own response.
  - If the gateway set `X-Request-Id` early and the service also returned one, the client would get the header **twice**.
  - So ShopLite's `RequestIdWebFilter` sets it at the last moment, just before the response is sent.

- **Rate limiting:**
  - The built-in **`RequestRateLimiter`** filter uses a **token bucket** stored in **Redis**, so every gateway instance shares the same counts.
  - **`replenishRate`** is how many tokens come back per second, **`burstCapacity`** is the bucket size, and a **`KeyResolver`** decides whose bucket it is (user, IP, API key).
  - Over the limit, the client gets **429 Too Many Requests**, plus `X-RateLimit-*` headers.
```java
@Bean
KeyResolver clientKeyResolver() {
    return exchange -> exchange.getPrincipal().map(p -> "user:" + p.getName())
            .switchIfEmpty(Mono.fromSupplier(() -> "ip:" + clientIp(exchange)));
}
```

- **Auth at the edge:**
  - The gateway is an **OAuth2 resource server**.
  - It rejects requests with a missing or invalid JWT with **401** before they reach any service, and it **forwards the `Authorization` header** unchanged.
  - The services validate the token **again** and check detailed authorities like `order:create`, because nothing guarantees that every request came through the gateway (**zero trust**).

- **Redis down → fail open:**
  - If Redis is unreachable, `RedisRateLimiter` **lets requests through** and logs an error, so a cache outage doesn't take the whole API down.
  - That's why the gateway's readiness probe doesn't include Redis.

**Follow-ups:**

### Q: What's the difference between an API Gateway and a Backend-for-Frontend (BFF)?
- An **API gateway** is one **generic** entry point for all clients.
  - It routes, authenticates and rate limits, but it doesn't contain business logic or shape responses for a particular screen.

- A **BFF** is a backend made **for one client type**, like one for the web app and one for the mobile app.
  - It **combines several service calls** into the response that screen needs, and it often holds the **OAuth2 login session**, so the browser only gets a cookie and never sees a token (TokenRelay, MS 12).
  - Many systems use both: a gateway in front, and BFFs behind or as part of it.

---

### Q: Why not put all security in the gateway and skip it in the services?
- Then any request that **bypasses the gateway**, like a call from inside the network, a misconfigured route or a compromised service, would get full access.
  - **Defense in depth** means each service still validates the token and checks its own permissions.

- The gateway does the **cheap, coarse** checks (valid token, rate limit) and stops bad traffic early.
  - The service knows its domain rules, such as "only the owner can see this order".

---

### Q: Doesn't the gateway become a single point of failure and a bottleneck?
- It can, so you run **several gateway instances** behind a load balancer.
  - They are stateless, and the rate-limit state lives in Redis, so any instance can serve any request.

- The reactive gateway uses **non-blocking I/O** on Netty, so a few threads handle many open connections while waiting for slow services.
  - Keep **business logic out** of the gateway, so it stays thin and fast.

---

### Q: How does the gateway know where to send `lb://product-service`?
- The `ReactiveLoadBalancerClientFilter` sees the **`lb://`** scheme and asks **Spring Cloud LoadBalancer** for an instance.
  - LoadBalancer gets the list from **Eureka** and picks one, round robin, exactly as order-service does for its own calls (Cloud 3).

- If no instance is registered, the gateway answers **503 Service Unavailable**.

## Cloud 5 — OpenFeign vs HTTP interface clients

**Answer:**
- Both let you call another service by writing only a **Java interface** with annotated methods.
  - The framework generates the implementation at runtime, so you never write the `RestClient` code for building URLs, setting headers and parsing JSON yourself.
  - They are called **declarative HTTP clients**.

- **Spring Cloud OpenFeign** (`@FeignClient`) was the classic choice in Spring Cloud.
  - It is now **feature-complete** and in **maintenance mode**: it gets fixes, but no new features.
  - **HTTP interface clients** (`@HttpExchange`) are built into **Spring Framework 6+** itself, run on `RestClient` or `WebClient`, and are what Spring recommends for new code.

- In ShopLite, order-service calls product-service through the HTTP interface **`ProductCatalogClient`**.
  - Boot 4 creates the client from **`@ImportHttpServices`** and the `spring.http.serviceclient.product-service.*` properties, and `lb://product-service` makes it load-balanced through Eureka.

**Key points:**
- **An HTTP interface client** is an interface with `@HttpExchange` on the type (a common path) and **`@GetExchange`, `@PostExchange`, `@PutExchange`, `@DeleteExchange`** on the methods.
  - The parameters use the same annotations as controllers: `@PathVariable`, `@RequestParam`, `@RequestBody`, `@RequestHeader`.
```java
@HttpExchange("/api/products")
public interface ProductCatalogClient {

    @PostExchange("/reservations")
    List<ReservedProduct> reserve(@RequestBody StockReservationRequest request);
}
```

- **Registering the client (Boot 4):**
  - `@ImportHttpServices` puts the interfaces into a named **group**, and each group gets its own base URL and timeouts from properties.
  - No factory code is needed.
  - Before Boot 4, you built it yourself with `HttpServiceProxyFactory`.
```java
@Configuration
@ImportHttpServices(group = "product-service", types = ProductCatalogClient.class)
class ProductCatalogClientConfig { }
```
```yaml
spring:
  http:
    serviceclient:
      product-service:
        base-url: lb://product-service
        connect-timeout: 2s
        read-timeout: 3s
```

- **OpenFeign** looks almost the same, but uses **Spring MVC annotations** on the interface and needs `spring-cloud-starter-openfeign` plus `@EnableFeignClients`.
  - It has its own stack of **encoders, decoders, error decoders and interceptors**, and its own timeout settings (`spring.cloud.openfeign.client.config.*`).
```java
@FeignClient(name = "product-service")
public interface ProductCatalogFeignClient {

    @PostMapping("/api/products/reservations")
    List<ReservedProduct> reserve(@RequestBody StockReservationRequest request);
}
```

- **Cross-cutting behaviour:**
  - With HTTP interfaces you customize the underlying **`RestClient.Builder`** per group, using the normal Spring tools: request interceptors, message converters and the configured HTTP client.
  - ShopLite adds the **token relay** interceptor this way.
  - Feign uses `RequestInterceptor` beans instead.
```java
@Bean
RestClientHttpServiceGroupConfigurer productServiceTokenRelay() {
    return groups -> groups.filterByName("product-service").forEachClient((group, builder) ->
            builder.requestInterceptor(tokenRelayInterceptor));
}
```

- **Errors:**
  - An HTTP interface client throws the normal **`RestClientException`** types, such as `HttpClientErrorException.NotFound` or `ResourceAccessException`, exactly like `RestClient`.
  - ShopLite's `ProductCatalog` catches them and turns them into domain exceptions.
  - Feign throws its own **`FeignException`** unless you write an `ErrorDecoder`.

- **Resilience:**
  - Both work with **Resilience4j**.
  - ShopLite puts `@Retry` and `@CircuitBreaker` on the `ProductCatalog` method that wraps the client, instead of on the interface.
  - That way the domain mapping and the fallback live in one class that you can test.

**Follow-ups:**

### Q: Why would you pick HTTP interface clients over OpenFeign today?
- They are part of **Spring Framework**, with **no extra dependency**, and they use the same `RestClient` (or `WebClient`), message converters and observability as the rest of the app.
  - One HTTP stack is easier to configure and debug than two.

- OpenFeign is in **maintenance mode**, so new Spring features, like Boot 4's HTTP service groups and API versioning support, arrive for HTTP interfaces first.
  - Existing Feign code doesn't need an urgent rewrite, but new clients should use `@HttpExchange`.

---

### Q: Can an HTTP interface client be reactive?
- Yes.
  - If the group is backed by **`WebClient`**, the methods can return **`Mono<T>`** or **`Flux<T>`**.
  - With `RestClient` they return plain values, `ResponseEntity<T>` or `void`, and block the calling thread, which is fine with virtual threads.

- The interface is the same either way.
  - Only the client behind it and the return types change.

---

### Q: Should the client interface be shared as a library between the two services?
- It's tempting: product-service publishes `ProductCatalogClient` and its DTOs as a jar, and order-service just uses it.
  - But it **couples the services' release cycles**, because every change to the jar forces both to upgrade, and the consumer can't keep only the fields it needs.

- ShopLite **copies** what it needs instead: order-service has its own `ReservedProduct` record with only the fields it reads.
  - **Contract tests** (Test 11) then catch it when the two sides drift apart.

## Cloud 6 — Distributed tracing — Micrometer Tracing + Zipkin / OpenTelemetry; centralized logging, correlation IDs

**Answer:**
- **Distributed tracing** follows **one request through every service** it touches.
  - The whole request is one **trace**, and each hop or step inside it is a **span** with its own start time and duration.
  - A tool like **Zipkin** draws the spans as a timeline, so I can see right away which service was slow or failed.

- In Spring Boot 3+, tracing is done by **Micrometer Tracing**, the replacement for **Spring Cloud Sleuth**.
  - It's a **facade**, like SLF4J for logging: my code and Spring's instrumentation talk to Micrometer, and a **bridge** (**Brave** or **OpenTelemetry**) does the real work and sends the spans to a backend such as Zipkin, Jaeger or Grafana Tempo.

- Tracing and **centralized logging** work together.
  - Every service writes its **trace ID** into each log line, all logs go to one place (ELK, Loki, Datadog), and searching for one trace ID shows **every log line of that request across all services**.
  - In ShopLite, a Zipkin trace shows the gateway, order-service and product-service spans of one order, and the same trace ID appears in all three consoles.

**Key points:**
- **Propagation between services:**
  - The trace ID travels in an HTTP header, by default the **W3C `traceparent`** header (`00-<traceId>-<parentSpanId>-01`).
  - The instrumented clients (`RestClient` from Boot's builder, `WebClient`, the gateway's Netty client) **add it** to outgoing calls, and the receiving service **continues the same trace** instead of starting a new one.
  - Older systems use **B3** headers (`X-B3-TraceId`), which Boot also accepts.
```yaml
management:
  tracing:
    propagation:
      produce: W3C              # default; consume accepts W3C and B3
```

- **Choosing the stack in Boot 4:**
  - **`spring-boot-starter-zipkin`** brings the **Brave** bridge plus the Zipkin reporter, so spans are sent straight to Zipkin's `/api/v2/spans`.
  - **`spring-boot-starter-opentelemetry`** brings the **OpenTelemetry** bridge and sends spans over **OTLP**, usually to an **OpenTelemetry Collector** that forwards them to any backend.
  - OTLP is the **vendor-neutral standard** most new systems choose, and Zipkin is the simplest to run locally.
```yaml
management:
  tracing:
    sampling:
      probability: 1.0          # dev: trace everything; production often 0.1
    export:
      zipkin:
        endpoint: http://localhost:9411/api/v2/spans
```

- **Context across threads:**
  - The current span lives in a **ThreadLocal**, so it is lost when work moves to another thread.
  - For **`@Async`** and scheduled tasks, Boot adds a **`ContextPropagatingTaskDecorator`** with one property.
  - In **reactive** code (the gateway), Reactor moves work between threads all the time, so **`spring.reactor.context-propagation: auto`** restores the trace ID into the log context (MDC) for every operator.
```yaml
spring:
  task:
    execution:
      propagate-context: true   # @Async listener logs the same trace ID
  reactor:
    context-propagation: auto   # WebFlux/gateway: trace ID in every log line
```

- **Correlation ID vs trace ID:**
  - A **correlation ID** (like ShopLite's **`X-Request-Id`**) is an ID the application creates and passes along itself, and it's often **shown to the client** for support tickets.
  - The **trace ID** is created by the tracing system and also gives **timings and parent-child structure**.
  - Many teams keep both and link them by adding the request ID as a **span tag** at the edge, so a support ticket with a request ID leads straight to the trace.
```java
ServerRequestObservationContext.findCurrent(exchange.getAttributes())
        .ifPresent(context -> context.addHighCardinalityKeyValue(KeyValue.of("request.id", requestId)));
```

- **Span tags vs metric tags:**
  - A **high-cardinality** key value (request ID, order ID) goes **only on the span**, where unique values are fine.
  - A **low-cardinality** key value (HTTP method, status) goes on the span **and** on the metric.
  - Putting a request ID on a metric would create a new time series for every request.

- **Cutting noise:**
  - Background calls like **Eureka heartbeats** use the same instrumented `RestClient`, so each one would become its own trace every few seconds.
  - An **`ObservationPredicate`** bean can drop observations, for example HTTP client calls that have **no parent** (not part of any request).
  - The **`management.observations.enable.*`** property switches off whole groups, such as Spring Security's filter-chain spans.
```java
@Bean
ObservationPredicate skipBackgroundClientCalls() {
    return (name, context) -> !(context instanceof ClientRequestObservationContext)
            || context.getParentObservation() != null;
}
```

**Follow-ups:**

### Q: What is sampling, and why not trace 100% in production?
- **Sampling** decides which requests are recorded.
  - Recording every span costs CPU, network and storage in the tracing backend, so production often samples **10% or less**.

- The decision is made **once, at the first service**, and travels in the `traceparent` header (the last `01` flag means sampled).
  - All later services follow it, so a trace is either **complete or not recorded at all**, never half-recorded.
  - Trace IDs still appear in the logs of unsampled requests.

---

### Q: What's the difference between Zipkin, Jaeger, OpenTelemetry and Micrometer Tracing?
- **Micrometer Tracing** is the **API inside the Spring app**, and **Brave** and **OpenTelemetry** are the **libraries (bridges)** that create and export the spans.

- **OpenTelemetry** is also a **standard and a wire protocol (OTLP)**, plus a **Collector** that receives, filters and forwards telemetry.
  - **Zipkin, Jaeger and Grafana Tempo** are **backends**: they store traces and show them in a UI.

---

### Q: Why not just use correlation IDs in the logs instead of tracing?
- A **correlation ID** only tells me which log lines belong together.
  - It doesn't show **how long each hop took**, which call was inside which, or where time was spent waiting.

- Tracing gives the **timeline and the call tree** for free, from Spring's instrumentation, without logging anything.
  - A correlation ID is still useful as a **client-facing ID**, so the best setup links the two.

---

### Q: Why do I see a span for the HTTP client call and a separate one for the server?
- The **client span** measures the call as order-service sees it, including the network and connection time.
  - The **server span** in product-service measures only the work done there.

- The gap between them is **network time or queuing**, which is often exactly what you are looking for when a call is slow.

## Cloud 7 — On Kubernetes: Eureka/Config Server vs K8s Services/ConfigMaps/Secrets

**Answer:**
- Kubernetes already does at the **platform level** what Eureka and Config Server do inside the app.
  - A **Service** gives a group of pods one **stable DNS name** and load-balances to them, which replaces **service discovery**.
  - **ConfigMaps** and **Secrets** hand each pod its configuration as **environment variables or files**, which replaces a **config server**.

- So on Kubernetes most teams **drop Eureka and Config Server**. order-service simply calls `http://product-service:9001`, and Spring Boot reads its config from what Kubernetes mounts, with no Spring Cloud dependency.
  - That means **fewer moving parts**, nothing extra to run and secure, and it works the same for services written in any language.

- Spring Cloud is still worth keeping when some services **run outside Kubernetes**, when you want config in **Git with history** and runtime refresh, or for a gradual migration.
  - **Spring Cloud Kubernetes** is the middle ground: it keeps Spring's `DiscoveryClient` and config abstractions but reads them from the **Kubernetes API** instead of Eureka and Config Server.

**Key points:**
- **Discovery with a Service:**
  - A Service has a fixed name and virtual IP.
  - Kubernetes keeps its list of endpoints up to date and includes only pods whose **readiness probe** passes (MS 11), so a starting or overloaded pod gets no traffic.
  - Clients just use the DNS name, and **kube-proxy** forwards to a ready pod.
```yaml
apiVersion: v1
kind: Service
metadata:
  name: product-service
spec:
  selector:
    app: product-service      # every pod with this label
  ports:
    - port: 9001
      targetPort: 9001
```

- **What changes in ShopLite:**
  - The Eureka client dependency and `eureka.*` settings go away, and every `lb://` address becomes the Service's DNS name.
  - The HTTP interface client and the gateway routes stay the same; only the URLs change.
```yaml
spring:
  http:
    serviceclient:
      product-service:
        base-url: http://product-service:9001   # was lb://product-service (Eureka + LoadBalancer)
```

- **Config with ConfigMaps and Secrets:**
  - A **ConfigMap** holds normal settings and a **Secret** holds passwords and keys.
  - They reach the pod as **environment variables** (Spring's relaxed binding turns `SPRING_DATASOURCE_URL` into `spring.datasource.url`) or as **mounted files**.
  - A mounted `application.yaml` is read through `spring.config.import`, and secret files through `configtree:` (Boot 6).
```yaml
spring:
  config:
    import:
      - "optional:file:/config/application.yaml"   # ConfigMap mounted as a file
      - "optional:configtree:/run/secrets/"        # one Secret key = one property
```

- **Refreshing config:**
  - When a ConfigMap changes, Kubernetes updates **mounted files** after a short delay but **never environment variables**.
  - Spring Boot doesn't rebind on its own, so the usual answer is a **rolling restart** (`kubectl rollout restart deployment/order-service`).
  - That replaces `@RefreshScope` + `/actuator/refresh`, and it's safer because every pod restarts with a clean, consistent config.

- **Load balancing is per connection, not per request:**
  - A Kubernetes Service balances at the **TCP level (L4)**.
  - A client that keeps one **keep-alive** or **HTTP/2** connection open sends all its requests to the **same pod**.
  - Eureka + Spring Cloud LoadBalancer picks an instance **per request**.
  - That's why teams with long-lived connections add a **service mesh** (Istio, Linkerd), which balances per request.

- **The gateway stays useful:**
  - Kubernetes has **Ingress** and the newer **Gateway API** for routing outside traffic into the cluster, and simple routing can move there.
  - Spring Cloud Gateway is still a good fit for **application-level** concerns like JWT checks, rate limits per user and request IDs, and it then routes to Service names instead of `lb://` names.

**Follow-ups:**

### Q: Is a Kubernetes Secret secure?
- A Secret is only **base64-encoded**, which is an encoding, not encryption.
  - Anyone who can read it through the API can decode it in one command.

- Real protection comes from **RBAC** (only the service's own account can read it), **encryption at rest** in etcd, and often an **external secret store** like HashiCorp Vault or a cloud secret manager, synced in by the **External Secrets Operator**.

---

### Q: What is Spring Cloud Kubernetes, and when would you use it?
- It implements Spring Cloud's interfaces on top of the **Kubernetes API**.
  - `DiscoveryClient` lists Service endpoints instead of Eureka instances, and ConfigMaps and Secrets become **property sources**, with optional **reload** when they change.

- It's useful for **migrating** an existing Spring Cloud system to Kubernetes without changing code, or when you need **per-request client-side load balancing**.
  - The downside is that the app now needs **permissions to read the Kubernetes API**.

---

### Q: Does Kubernetes replace Resilience4j and circuit breakers?
- **No.**
  - Kubernetes restarts **dead** pods and removes **unready** ones from the Service, but it doesn't stop one service from waiting on a **slow** dependency.

- Timeouts, retries and circuit breakers are still needed, either in the app with **Resilience4j** or in a **service mesh**, which can do retries, timeouts and outlier detection for every service without code.

---

### Q: Which is better on Kubernetes: Eureka or Kubernetes Services?
- For services that all run inside the cluster, **Kubernetes Services**: they're built in, always up to date with pod health, and need no extra server or client library.

- **Eureka** makes sense when services **outside the cluster** (VMs, another data center) must find each other too, or when you rely on Spring Cloud LoadBalancer features like **per-request balancing** or zone preference.
