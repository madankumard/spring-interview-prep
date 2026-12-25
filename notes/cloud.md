# Spring Cloud — Notes

## Cloud 1 — Retired Netflix stack and replacements (Hystrix → Resilience4j, Ribbon → LoadBalancer, Zuul → Gateway, Sleuth → Micrometer Tracing); release trains and Boot compatibility

**Answer:**
- The first generation of Spring Cloud was built on **Netflix OSS** libraries: **Hystrix** for circuit breakers, **Ribbon** for client-side load balancing, **Zuul** as the API gateway and **Eureka** for discovery. Netflix stopped developing most of them, so Spring put them into **maintenance mode** in 2018 and **removed** Hystrix, Ribbon and Zuul in the **2020.0** release train. Only **Eureka** is still supported.

- Each one has a current replacement. Hystrix became **Resilience4j**, Ribbon became **Spring Cloud LoadBalancer**, Zuul became **Spring Cloud Gateway**, and **Sleuth** (tracing) became **Micrometer Tracing**, which is part of Boot 3+ itself. If an interviewer mentions `@HystrixCommand` or `@EnableZuulProxy`, the right answer is that these no longer exist in current Spring.

- Spring Cloud is a set of projects released together as a **release train** (for example `2026.0.1`), and each train works with **one specific Spring Boot line**. You import the **`spring-cloud-dependencies` BOM** once, and it picks matching versions for every Spring Cloud starter. In ShopLite, the `shoplite-ms` parent pom imports train `2026.0.1` for Boot `4.2.1`.

**Key points:**
- **Hystrix → Resilience4j:** Hystrix ran every call in its own thread pool and was heavy to configure. **Resilience4j** is a small, functional library with separate modules (circuit breaker, retry, rate limiter, bulkhead, time limiter) that you combine with annotations. ShopLite uses it directly on the order → product call (MS 10).
```java
@Retry(name = "productService")
@CircuitBreaker(name = "productService", fallbackMethod = "reserveWhenCircuitOpen")
public List<ReservedProduct> reserve(List<StockReservationRequest.Line> lines) { ... }
```

- **Ribbon → Spring Cloud LoadBalancer:** a **client-side load balancer** picks one instance of a service from the list it gets from discovery, using **round robin** by default. You enable it by marking a `RestClient.Builder` as **`@LoadBalanced`**, or for HTTP interface clients by setting the group's base URL to **`lb://<service-name>`**, and then calling the service by its **name** instead of host and port (ShopLite M7 uses `lb://product-service`).
```java
@Bean
@LoadBalanced
RestClient.Builder restClientBuilder() {
    return RestClient.builder();   // base URL becomes http://product-service
}
```

- **Zuul → Spring Cloud Gateway:** Zuul 1 was blocking, with one thread per request. **Spring Cloud Gateway** comes in two flavours: a **reactive** one on WebFlux and Netty, and a **Server MVC** one on normal servlets and virtual threads. Both use **routes**, **predicates** (which requests match) and **filters** (what to change), configured in YAML (Cloud 4).

- **Sleuth → Micrometer Tracing:** Sleuth added trace and span IDs to logs and calls in Spring Cloud. Since Boot 3, **Micrometer Tracing** does the same as part of Boot's **observability** support, and sends traces to **Zipkin** or **OpenTelemetry** (Cloud 6). Sleuth does not work with Boot 3+.

- **Release trains and the BOM:** older trains had London Underground names (Hoxton, Greenwich and so on), and since 2020 they use **calendar versions** like `2025.1` or `2026.0`. You never set versions on Spring Cloud starters yourself: the BOM does it.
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

- **Compatibility check at startup:** Spring Cloud has a **compatibility verifier**. If the Boot version doesn't match the train, the app **fails at startup** with a message saying the Boot version isn't compatible with this release train. You fix it by upgrading Boot and the train **together**, using the compatibility table on the Spring Cloud project page.

**Follow-ups:**

### Q: Why did Spring move away from the Netflix libraries?
- Netflix itself stopped active development of **Hystrix**, **Ribbon** and **Zuul 1**, so they received no new features and only few fixes. Spring could not build on libraries that were no longer moving forward.

- The replacements also fit modern Spring better. Resilience4j is lighter than Hystrix, Gateway is non-blocking or runs on virtual threads, and Micrometer Tracing is built into Boot instead of being a separate Spring Cloud project.

---

### Q: Is Eureka retired too?
- No. **Eureka** is the one Netflix project that is still supported, as **`spring-cloud-starter-netflix-eureka-server`** and **`-client`**. It works well and is simple, so many companies still use it.

- On **Kubernetes**, many teams don't need Eureka at all, because Kubernetes **Services** and DNS already do discovery and load balancing (Cloud 7).

---

### Q: How do you choose the Spring Cloud version for a project?
- First choose the **Spring Boot** version, then look up the **matching release train** in the compatibility table on spring.io, and set it as the BOM version. A new project from **start.spring.io** gets the right pair automatically when you add a Spring Cloud dependency.

- When you upgrade Boot to a new minor or major version, you usually have to upgrade the Spring Cloud train at the same time, otherwise the compatibility verifier stops the app at startup.

---

### Q: What replaced Feign?
- **Spring Cloud OpenFeign** still exists, but it is now **feature-complete** and in maintenance mode. For new code, Spring recommends the **HTTP interface clients** (`@HttpExchange`) that are built into Spring Framework itself, which ShopLite uses for order → product (Cloud 5).

## Cloud 2 — Config Server, @RefreshScope, Spring Cloud Bus; externalized config and 12-factor app

**Answer:**
- **Externalized config** means the settings that change between environments (URLs, passwords, limits, log levels) live **outside the jar**, so the **same artifact** runs in dev, test and prod. This is factor III of the **12-factor app**: "store config in the environment", never in code.

- **Spring Cloud Config Server** is a small app that keeps the configuration of **all services in one place**, usually a **Git repository**, and serves it over HTTP. Each service asks for it at startup with **`spring.config.import: configserver:...`**, using its **`spring.application.name`** to get its own file. In ShopLite, `config-server` (8888) serves `config-repo/`, and the services keep only their port, name and the import locally.

- **`@RefreshScope`** lets a bean pick up changed config **without a restart**: after `POST /actuator/refresh`, the bean is recreated with the new values on its next use. **Spring Cloud Bus** spreads that refresh to **every instance** through a message broker (RabbitMQ or Kafka), so you don't have to call each instance yourself.

**Key points:**
- **Which files a service gets:** Config Server merges **`application.yaml`** (shared by every service), **`{application}.yaml`** (one service) and **`{application}-{profile}.yaml`** (one service in one profile). The more specific file wins. In ShopLite, the probe groups and graceful shutdown live once in the shared file, and `order-service.yaml` holds order-service's datasource and Resilience4j.
```text
GET /order-service/default  ->  order-service.yaml  +  application.yaml
GET /order-service/prod     ->  order-service-prod.yaml  +  order-service.yaml  +  application.yaml
```

- **The client side:** the service adds `spring-cloud-starter-config` and imports the server. Without the **`optional:`** prefix, the service **refuses to start** when Config Server can't be reached (`ConfigClientFailFastException`), which is safer than starting with missing settings. The old **`bootstrap.yml`** approach is gone: `spring.config.import` replaced it.
```yaml
spring:
  application:
    name: order-service
  config:
    import: "configserver:http://localhost:8888"
```

- **Backends:** **Git** is the normal production choice, because every config change gets a **commit, a review and a rollback**, and the **label** in the URL picks a branch or tag. The **native** profile serves a plain folder, which is handy for local development (ShopLite uses it). **Vault** is the usual backend for secrets.

- **`@RefreshScope` in action:** the bean is created lazily behind a proxy. On refresh, Spring **throws the bean away**, and the next call builds a new one with the new values. In ShopLite, `FakePaymentGateway` reads its decline limit this way, so lowering the limit in `config-repo/` and calling refresh changes it for the next order.
```java
@Service
@RefreshScope
public class FakePaymentGateway implements PaymentGateway {
    public FakePaymentGateway(@Value("${shoplite.payment.sandbox.decline-above}") BigDecimal declineAbove) { ... }
}
```

- **What refresh does:** `POST /actuator/refresh` reloads the config, answers with the **list of keys that changed**, rebuilds `@RefreshScope` beans, rebinds **mutable (setter-based) `@ConfigurationProperties`** beans and applies new **`logging.level.*`** values. It refreshes **only the instance you call**. **Spring Cloud Bus** fixes that: one `POST /actuator/busrefresh` puts a message on the broker, and every instance refreshes itself.

- **Secrets don't belong in Git as plain text.** Config Server can store **encrypted values** (`{cipher}...`) that it decrypts before serving, or read them from **Vault**. On Kubernetes, passwords usually come from **Secrets** as environment variables, which also override anything from Config Server.

**Follow-ups:**

### Q: What happens if Config Server goes down?
- **Running services keep working** with the config they already loaded. A refresh during the outage simply changes nothing.

- **New instances can't start**, because they can't fetch their config, and that's on purpose when the import isn't `optional:`. So in production you run **at least two** Config Server instances behind a load balancer, and clients can be configured to **retry** at startup.

---

### Q: What can't @RefreshScope change at runtime?
- Anything that was **used once at startup** keeps its old value, for example `server.port`, the size of an already created connection pool, or the security filter chain. Those changes still need a **restart**.

- It also only affects beans that are in refresh scope or are **mutable** `@ConfigurationProperties` classes with setters. A plain `@Value` field in a normal singleton keeps the value it got at startup.

- **Records are not refreshed.** A `@ConfigurationProperties` **record** is bound once through its constructor, so refresh reports the key as changed but the record keeps the old value. You can't fix that with `@RefreshScope` either: a record is `final`, so Spring can't create the proxy subclass, and the app fails at startup.

---

### Q: Do the local application.yaml values or the Config Server values win?
- By default, **Config Server wins**: its property sources come before the service's own `application.yaml`. That's on purpose, so operations can change a value centrally without rebuilding the service.

- **Environment variables** and command-line arguments still win over both, which is how a single instance can be overridden in an emergency.

---

### Q: Do you still need Config Server on Kubernetes?
- Often not. Kubernetes **ConfigMaps** and **Secrets** give each pod its config as files or environment variables, and Spring Boot reads them without any Spring Cloud dependency (Cloud 7).

- Config Server is still useful when you want **Git history** for config, **one place for many environments**, or the same setup outside Kubernetes.

## Cloud 3 — Service discovery — client-side vs server-side; Eureka (registration, heartbeats, self-preservation) + Spring Cloud LoadBalancer

**Answer:**
- **Service discovery** lets services find each other **by name** instead of a fixed host and port. Instances come and go all the time, through scaling, restarts and new containers with new addresses, so a hard-coded URL like `http://localhost:9001` breaks as soon as there is a second instance or the first one moves.

- With **client-side discovery**, the caller asks a **registry** for the list of instances and **picks one itself**: this is Eureka plus Spring Cloud LoadBalancer. With **server-side discovery**, the caller sends every request to **one fixed address**, such as a Kubernetes Service or a cloud load balancer, and that component picks the instance.

- In ShopLite, `discovery-server` (Eureka, 8761) is the registry. Every service **registers** itself at startup, and order-service calls **`lb://product-service`**, so each call goes to one of the registered product-service instances, **round robin**.

**Key points:**
- **Registration and heartbeats:** at startup an instance **registers** its name, host and port. Then it sends a **heartbeat** (a "renew") every **30 seconds**. If Eureka gets no heartbeat for **90 seconds**, it **evicts** the instance. On a graceful shutdown, the instance **deregisters** right away. ShopLite uses 5 s and 15 s locally, so changes show up quickly.
```yaml
eureka:
  client:
    service-url:
      defaultZone: http://eureka-client:eureka-pass@localhost:8761/eureka/
  instance:
    lease-renewal-interval-in-seconds: 5
    lease-expiration-duration-in-seconds: 15
```

- **Spring Cloud LoadBalancer** is the client-side load balancer that replaced Ribbon. It keeps a **cached list** of instances from Eureka and picks one per call, round robin by default. For an HTTP interface client, the group's base URL **`lb://product-service`** switches it on, with no Java code. For a plain `RestClient`, you mark the builder **`@LoadBalanced`**.
```yaml
spring:
  http:
    serviceclient:
      product-service:
        base-url: lb://product-service
```

- **Everything is cached, so the list can be stale.** The client refreshes its registry copy every 30 s, the Eureka server caches its answers for 30 s, and LoadBalancer caches its list for 35 s. A **crashed** instance can therefore still be picked for a while. That's why discovery goes together with a **retry on connect failures** (the next attempt picks another instance) and a **circuit breaker**.

- **Self-preservation:** if Eureka suddenly receives far fewer heartbeats than expected (below **85%**), it assumes a **network problem** between itself and the instances, not that they all died. It then **stops evicting** anyone, and the dashboard shows a red "EMERGENCY" warning. That keeps healthy instances in the registry during a network split, at the cost of sometimes keeping dead ones.

- **No instance at all:** if nothing is registered under the name, LoadBalancer throws `IllegalStateException: No instances available for product-service`. Map that like any other "service unavailable" error. In ShopLite, it becomes the catalog's **503**, and the circuit breaker counts it.

- **Eureka favours availability (AP in CAP).** Several Eureka servers replicate to each other as peers, and each one answers from its own copy, even if that copy is a little out of date. In production you run **two or three** Eureka servers, and clients list all of them in `defaultZone`.

**Follow-ups:**

### Q: What happens when an instance crashes without deregistering?
- Eureka keeps it until its **lease expires** (90 s by default), and clients keep it in their caches a little longer. During that time, some calls go to the dead instance and **fail on connect**.

- A **retry** that only fires on connect failures sends the request to **another instance**, so callers just see a slower response. In ShopLite, with one of two product instances killed, every order still succeeded, each taking about 2.3 s.

---

### Q: What happens if Eureka itself goes down?
- Clients keep using their **last cached registry**, so calls between already-known instances keep working. New instances can't register, and nobody learns about changes until Eureka is back.

- That's why production runs **several Eureka servers** that replicate to each other.

---

### Q: Client-side or server-side discovery — which would you choose?
- **Client-side** (Eureka + LoadBalancer) gives the caller control over the choice, with retries on another instance, zones and custom rules. It needs a discovery library in every service, though.

- **Server-side** keeps the services simple and works for any language. On **Kubernetes**, Services and DNS already do this, so most teams there drop Eureka (Cloud 7).

---

### Q: Why disable self-preservation in local development?
- With only a few instances, stopping one already drops the heartbeats below the 85% threshold. Eureka would then stop evicting and keep dead instances forever, which is confusing while you test.

- In **production** you leave it **on**, because a network split is exactly the case it protects against.
