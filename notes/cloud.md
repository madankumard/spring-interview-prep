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

- **Ribbon → Spring Cloud LoadBalancer:** a **client-side load balancer** picks one instance of a service from the list it gets from discovery, using **round robin** by default. You enable it by marking the `RestClient.Builder` as **`@LoadBalanced`** and calling the service by its **name** instead of host and port (ShopLite M7).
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
