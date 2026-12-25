# Spring Interview Prep — Questions + Hands-On Roadmap

## How to use this file

**Daily workflow (with Claude Code, see CLAUDE.md):**
1. Pick the next question and ask Claude Code by its ID, e.g. `Core 5` or `JPA 14`.
2. Claude answers interview-style, shows code where useful, and appends the answer to `notes/<topic>.md`.
3. Type the code yourself into the ShopLite project (`shoplite/`, or `shoplite-ms/` from Phase 7 on) and run it.
4. Tick `[x]` here once you can **explain it out loud** AND **point to code** that shows it.

**Question IDs:** `Core`, `Boot`, `REST`, `JPA`, `AOP`, `Security`, `MS` (Microservices), `Cloud`, `Test` + number.

**Suggested order:** Core → Boot → REST → JPA → AOP → Security → Test → MS 1–10 → Phase 7 split (MS 13, MS 11, Cloud 1–4, MS 12, Cloud 5–7, Test 11).
This follows the project phases in Part 1, so the code builds up naturally.

⭐ = high priority (do these first if short on time).

---

## Part 1 — Hands-On Roadmap (one project, built in phases)

Build ONE realistic app and grow it: **"ShopLite" — products, orders, inventory, users.**
The phases below are the project context Claude uses to fit code examples into one app.
You don't need to do them separately — answering the questions in order covers them.

### Phase 0 — Setup (½ day)
- [ ] Git repo + this file + README with a "What I learned" log
- [ ] Java 25, latest Spring Boot via start.spring.io (Web, JPA, Validation, PostgreSQL, Actuator, Testcontainers)
- [ ] Docker Desktop running (needed for Postgres + Testcontainers)

### Phase 1 — Spring Core playground (1–2 days) → Core Q1–19
- [ ] Plain module (no web): `NotificationService` with Email/SMS implementations → DI, @Primary, @Qualifier
- [ ] Break it on purpose: trigger NoUniqueBeanDefinitionException and NoSuchBeanDefinitionException, then fix
- [ ] Log every lifecycle callback (constructor, @PostConstruct, BeanPostProcessor, @PreDestroy)
- [ ] Singleton vs prototype demo; inject prototype into singleton, fix with ObjectProvider
- [ ] Create a circular dependency, see Boot fail, fix it
- [ ] @Profile("dev"/"prod") beans + @ConditionalOnProperty

### Phase 2 — Boot + REST API (3–4 days) → Boot + REST sections
- [ ] Product & Order CRUD with @RestController, DTOs (records), ResponseEntity, 201 + Location
- [x] @Valid validation + @RestControllerAdvice returning ProblemDetail
- [ ] Pagination & sorting with Pageable
- [ ] @ConfigurationProperties for app settings; application-dev.yml / application-prod.yml
- [ ] Idempotency key on POST /orders
- [x] API versioning (Spring 7 built-in or header-based)
- [ ] springdoc OpenAPI / Swagger UI
- [ ] Actuator health, metrics, custom health indicator
- [x] A HandlerInterceptor AND a Filter that both log a request ID → compare
- [ ] Enable virtual threads, observe thread names in logs

### Phase 3 — Data JPA deep dive (3–4 days) → JPA section
- [ ] Entities: Product, Order, OrderItem, Customer with proper owning side / mappedBy
- [ ] Flyway migrations (ddl-auto = validate)
- [ ] Reproduce N+1 with SQL logging ON, then fix with JOIN FETCH and @EntityGraph
- [ ] Reproduce LazyInitializationException (open-in-view=false), then fix properly
- [ ] Interface + record projections
- [ ] Specifications for dynamic product search
- [ ] @Version optimistic locking on inventory; simulate two concurrent updates
- [ ] Transaction propagation demo: REQUIRED vs REQUIRES_NEW (audit log that survives rollback)
- [ ] Self-invocation bug with @Transactional — reproduce and fix
- [ ] Publish an OrderPlaced event: @EventListener vs @TransactionalEventListener(AFTER_COMMIT)
- [ ] Auditing (@CreatedDate, @LastModifiedBy)
- [ ] Batch insert 10k rows: compare IDENTITY vs SEQUENCE

### Phase 4 — AOP (1 day) → AOP section
- [x] Custom @LogExecutionTime annotation + @Around aspect
- [x] Aspect for auditing service calls (@AfterReturning / @AfterThrowing)
- [x] Two aspects with @Order — print execution order
- [x] Prove self-invocation skips advice

### Phase 5 — Security (3–4 days) → Security section
- [x] SecurityFilterChain bean (no WebSecurityConfigurerAdapter)
- [x] Users in DB via UserDetailsService + BCrypt
- [x] Stateless JWT using OAuth2 Resource Server (issue tokens from an auth endpoint or Keycloak)
- [x] Roles vs authorities; @PreAuthorize on service methods
- [x] Custom AuthenticationEntryPoint (401) and AccessDeniedHandler (403)
- [x] CORS config for a frontend origin; explain why CSRF is disabled for stateless API
- [x] Rate-limit login attempts

### Phase 6 — Testing (woven in, plus 2 dedicated days) → Testing section
- [ ] Unit tests with JUnit 5 + Mockito for services
- [ ] @WebMvcTest controller tests with MockMvc/MockMvcTester + @MockitoBean
- [ ] @DataJpaTest with Testcontainers Postgres + @ServiceConnection
- [ ] Security tests: @WithMockUser and jwt()
- [ ] One full @SpringBootTest(RANDOM_PORT) end-to-end test
- [ ] WireMock for an external "payment" API

### Phase 7 — Split into microservices (5–7 days) → Microservices + Cloud sections
Built in a new project **`shoplite-ms/`** (multi-module Maven, same IntelliJ window as a second Maven project, own `compose.yaml`).
The monolith in `shoplite/` stays frozen as the "before" picture. Do the steps in this order:
- [ ] Freeze the monolith: git tag `monolith-final`
- [ ] Create `shoplite-ms/` parent pom; product-service (9001) + order-service (9002), each with its own database → MS 2, 3
- [ ] order-service calls product-service with HTTP interface clients (@HttpExchange) → MS 4, Cloud 5
- [ ] Move Resilience4j circuit breaker + retry + timeout with fallback onto that call → MS 10
- [ ] Redis cache for product lookups in product-service (@Cacheable, TTL, eviction on update) → MS 13
- [ ] Liveness/readiness probes on every service → MS 11
- [ ] Config Server (8888) for shared config → Cloud 2
- [ ] Eureka discovery-server (8761) + Spring Cloud LoadBalancer → Cloud 3
- [ ] Spring Cloud Gateway (8080) in front: routes, rate limiting → Cloud 4
- [ ] Auth at the gateway + TokenRelay to the services → MS 12 (notes only; Keycloak TokenRelay + mTLS = separate project, see `shoplite-ms-plan.md` §8)
- [ ] Micrometer Tracing + Zipkin; trace ID in every log line → Cloud 6
- [ ] Coding revisit of MS questions that need several services (ask as `MS N code`):
  - [ ] Saga (orchestration over REST): order-service reserves stock in product-service, cancels the reservation when payment fails → MS 5, 6
  - [ ] Transactional Outbox: order-service writes an event row in the same transaction; a scheduled relay sends it to product-service → MS 7
  - [ ] Idempotent consumer: product-service ignores a duplicate event/request (processed-event table or idempotency key) → MS 8
- [ ] docker-compose for everything
- [ ] Contract test between order-service and product-service → Test 11
- [ ] (Optional) inventory-service as a third service

### Phase 8 — Modern extras (optional, 1–2 days)
- [ ] Buildpacks image (`mvnw spring-boot:build-image`), layered jars

---

## Part 2 — Question Bank

### 1. Spring Core (ID: Core)

**Must-know**
- [x] ⭐ **1.** What is Spring?
- [x] ⭐ **2.** IoC and DI — how they enable loose coupling (with code example)
- [x] ⭐ **3.** What is a Spring bean? What does the IoC container do?
- [x] ⭐ **4.** BeanFactory vs ApplicationContext (one-liner)
- [x] ⭐ **5.** Full bean lifecycle walkthrough
- [x] ⭐ **6.** What are the different bean scopes in Spring?
- [x] ⭐ **7.** Singleton vs prototype — the differences
- [x] ⭐ **8.** Are singleton beans thread-safe? How to make them safe?
- [x] ⭐ **9.** Constructor vs setter vs field injection — why constructor is preferred

**Configuration & annotations**
- [x] **10.** How does @ComponentScan find beans?
- [x] ⭐ **11.** @Component vs @Service vs @Repository vs @Controller
- [x] ⭐ **12.** @Bean vs @Component
- [x] ⭐ **13.** How does @Autowired resolve dependencies (type → qualifier → name)?
- [x] **14.** @Value vs @ConfigurationProperties (incl. records)
- [x] **15.** @Profile and @Conditional (foundation of auto-configuration)
- [x] **16.** @Lazy — what and when

**Advanced**
- [x] **17.** Prototype inside singleton (ObjectProvider)
- [x] ⭐ **18.** Circular dependencies — resolution, constructor injection failure, Boot 2.6+ behaviour
- [x] **19.** Design patterns in Spring (Singleton, Factory, Proxy, Template, Observer)

---

### 2. Spring Boot (ID: Boot)

**Must-know**
- [x] **1.** What is Spring Boot and how is it different from plain Spring?
- [x] ⭐ **2.** What happens step by step in SpringApplication.run()?
- [x] ⭐ **3.** What @SpringBootApplication combines and what each part does
- [x] ⭐ **4.** How auto-configuration works (AutoConfiguration.imports, @Conditional*)
- [x] **5.** Embedded servers — swap Tomcat for Jetty (Undertow dropped in Boot 4), change port, disable web server

**Configuration**
- [x] ⭐ **6.** Externalized config precedence (properties, YAML, env vars, CLI args) — short: precedence order only
- [x] **7.** spring.config.import and loading external config/secrets

**Production readiness**
- [x] ⭐ **8.** Actuator — key endpoints, exposing, securing
- [x] ⭐ **9.** Observability with Micrometer — metrics, tracing, trace IDs in logs
- [x] **10.** Logging — runtime level changes, log groups, Logback
- [x] **11.** Graceful shutdown

**Modern Boot (3+/4)**
- [x] **12.** Virtual threads
- [x] **13.** Executable JAR internals, layered jars, Buildpacks
- [x] **14.** DevTools — what it does, why it's off in production

---

### 3. Spring REST, incl. Spring MVC (ID: REST)

**REST fundamentals**
- [x] **1.** What is REST? Constraints, resources, URL design
- [x] ⭐ **2.** Safe vs idempotent methods; why idempotency matters
- [x] ⭐ **3.** PUT vs PATCH vs POST
- [x] **4.** Making POST idempotent (idempotency keys)
- [x] ⭐ **5.** Key status codes (200, 201+Location, 204, 400, 401 vs 403, 404, 409, 422, 500)

**Spring MVC core**
- [x] **6.** @RestController vs @Controller + @ResponseBody
- [x] ⭐ **7.** @PathVariable vs @RequestParam vs @RequestBody vs @RequestHeader; @RequestMapping shortcuts, consumes/produces
- [x] **8.** ResponseEntity vs @ResponseStatus
- [x] ⭐ **9.** HttpMessageConverter and content negotiation
- [x] **10.** Request flow through DispatcherServlet (HandlerMapping → HandlerAdapter → converter)
- [x] **11.** Why DTOs instead of exposing entities
- [x] **12.** Filter vs HandlerInterceptor vs AOP

**Errors & validation**
- [x] ⭐ **13.** @RestControllerAdvice + @ExceptionHandler returning ProblemDetail (RFC 9457)
- [x] ⭐ **14.** @Valid / @Validated, custom validators, MethodArgumentNotValidException

**API design**
- [x] **15.** API versioning strategies; Spring Framework 7 built-in versioning

**HTTP clients**
- [x] ⭐ **16.** RestTemplate vs WebClient vs RestClient — which to use today; HTTP interface clients (@HttpExchange)

---

### 4. Spring Data JPA (ID: JPA)

**Fundamentals**
- [x] **1.** JDBC vs JPA vs Hibernate vs Spring Data JPA
- [x] ⭐ **2.** Entity states (transient, managed, detached, removed)
- [x] ⭐ **3.** Persistence context and dirty checking
- [x] **4.** persist() vs merge(); what save() really does; getReferenceById vs findById
- [x] **5.** Flush timing and flush modes

**Schema & mapping**
- [x] ⭐ **6.** Flyway / Liquibase vs ddl-auto
- [x] **7.** ID generation strategies (IDENTITY, SEQUENCE, UUID) and batching impact
- [x] **8.** Owning side, mappedBy, bidirectional helper methods; @ManyToMany vs join entity
- [x] **9.** Cascade types vs orphanRemoval
- [x] **10.** List vs Set for to-many; MultipleBagFetchException
- [x] **11.** equals()/hashCode() for entities
- [x] **12.** @Embeddable, inheritance strategies, enum mapping (STRING vs ORDINAL), AttributeConverter, composite keys (@EmbeddedId)

**Fetching & performance**
- [x] ⭐ **13.** LAZY vs EAGER; why ManyToOne should be lazy
- [x] ⭐ **14.** LazyInitializationException and open-in-view (OSIV) — right fixes vs anti-patterns
- [x] ⭐ **15.** N+1 problem — JOIN FETCH, @EntityGraph, batch size
- [x] **16.** Projections — interface, DTO, record
- [x] **17.** Efficient batch inserts/updates
- [x] **18.** L1 vs L2 cache, query cache

**Repositories**
- [x] **19.** Repository hierarchy (CrudRepository, ListCrudRepository, JpaRepository)
- [x] **20.** Derived queries vs @Query (JPQL / native)
- [x] **21.** @Modifying and clearAutomatically
- [x] **22.** Specifications / Criteria API / Querydsl
- [x] **23.** Pagination & sorting — Pageable in the API (page/size/sort params), Page vs Slice vs keyset (scroll)
- [x] **24.** Custom repository implementations
- [x] **25.** Auditing (@CreatedDate, @LastModifiedBy, @EnableJpaAuditing)

**Transactions & concurrency**
- [x] ⭐ **26.** How @Transactional works (proxies, self-invocation, checked vs unchecked rollback)
- [x] ⭐ **27.** Propagation — REQUIRED vs REQUIRES_NEW
- [x] **28.** Isolation levels and anomalies
- [x] **29.** What readOnly = true really does
- [x] ⭐ **30.** Optimistic (@Version) vs pessimistic locking
- [x] **31.** ApplicationEvent, @EventListener, @TransactionalEventListener (run after commit)

**Production & testing**
- [x] **32.** HikariCP connection pooling
- [x] **33.** Soft delete (Hibernate @SoftDelete)

---

### 5. Spring AOP (ID: AOP)

- [x] ⭐ **1.** What is AOP, what problems it solves, and terminology (aspect, advice, join point, pointcut, target, weaving)
- [x] ⭐ **2.** Advice types and when to use each; why @Around is most powerful, forgetting proceed(), JoinPoint vs ProceedingJoinPoint
- [x] ⭐ **3.** How Spring AOP works internally — JDK proxy vs CGLIB
- [x] ⭐ **4.** Self-invocation problem and final/private/static limits — why they bypass @Transactional/@Async, and fixes
- [x] ⭐ **5.** Spring features built on AOP (@Transactional, @Cacheable, @Async, @PreAuthorize, @Retryable)
- [x] ⭐ **6.** Custom annotation aspect (e.g. @LogExecutionTime) and pointcut expressions — execution, within, @annotation, args
- [x] **7.** Ordering multiple aspects (@Order)
- [x] **8.** Spring AOP vs AspectJ

---

### 6. Spring Security (ID: Security)

**Avoid outdated answers:** WebSecurityConfigurerAdapter → SecurityFilterChain bean; antMatchers/authorizeRequests → requestMatchers/authorizeHttpRequests; @EnableGlobalMethodSecurity → @EnableMethodSecurity; default encoder = DelegatingPasswordEncoder (BCrypt).

**Architecture**
- [x] ⭐ **1.** Filter chain — DelegatingFilterProxy → FilterChainProxy → SecurityFilterChain
- [x] ⭐ **2.** Core components — SecurityContextHolder, Authentication, AuthenticationManager, ProviderManager (supports()), AuthenticationProvider, UserDetailsService; ThreadLocal with @Async and virtual threads
- [x] ⭐ **3.** Username/password authentication flow
- [x] ⭐ **4.** Configuring with SecurityFilterChain; multiple chains

**Authorization**
- [x] **5.** URL authorization — authorizeHttpRequests, requestMatchers; Role vs Authority (ROLE_ prefix)
- [x] ⭐ **6.** Method security — @EnableMethodSecurity, @PreAuthorize vs @Secured
- [x] **7.** 401 vs 403 — AuthenticationEntryPoint vs AccessDeniedHandler

**Passwords**
- [x] **8.** PasswordEncoder / DelegatingPasswordEncoder, BCrypt/Argon2, salting

**Stateful vs stateless**
- [x] ⭐ **9.** Session vs token auth; SessionCreationPolicy.STATELESS
- [x] ⭐ **10.** JWT structure (header, payload, signature); signed vs encrypted
- [x] ⭐ **11.** Implementing JWT — custom filter vs OAuth2 Resource Server
- [x] **12.** Access vs refresh tokens, expiry, revocation; logout in stateless vs stateful apps

**OAuth2 / OIDC**
- [x] **13.** OAuth2 roles; OAuth2 vs OIDC vs JWT
- [x] ⭐ **14.** Grant types — Authorization Code + PKCE, Client Credentials (service-to-service); deprecated flows
- [x] **15.** oauth2Login vs oauth2ResourceServer vs Spring Authorization Server

**Attacks & protection**
- [x] ⭐ **16.** CSRF — when to disable, when not to
- [x] **17.** CORS in Spring Security
- [x] **18.** REST API security best practices (incl. brute-force protection, rate limiting)

---

### 7. Microservices — concepts & patterns (ID: MS)

**Fundamentals**
- [x] **1.** Monolith vs modular monolith vs microservices; when NOT to use microservices
- [x] **2.** How to split a monolith into services — by business capability, DDD bounded contexts; migrating step by step with Strangler Fig
- [x] **3.** Database per service — why, and the problems it creates
- [x] **4.** Sync (REST) vs async (messaging) communication

**Data consistency**
- [x] ⭐ **5.** Why avoid distributed transactions / 2PC
- [x] ⭐ **6.** Saga — choreography vs orchestration
- [x] ⭐ **7.** Transactional Outbox
- [x] ⭐ **8.** Eventual consistency, CAP theorem, idempotent consumers
- [x] **9.** CQRS and event sourcing basics

**Resilience**
- [x] ⭐ **10.** Circuit breaker, retry, timeout, bulkhead, rate limiter — with Resilience4j (circuit breaker states, fallbacks)

**Operations**
- [x] **11.** Actuator liveness/readiness probes; containerizing recap (Dockerfile vs Buildpacks — see Boot 13)
- [x] **12.** Securing service-to-service calls — Gateway TokenRelay, mTLS (Client Credentials already covered in Security 14) — do after Cloud 4 (needs the gateway)

**Performance**
- [x] **13.** Distributed caching — @Cacheable with Redis, cache-aside, TTL and invalidation

---

### 8. Spring Cloud (ID: Cloud)

- [x] ⭐ **1.** Retired Netflix stack and replacements (Hystrix → Resilience4j, Ribbon → LoadBalancer, Zuul → Gateway, Sleuth → Micrometer Tracing); release trains and Boot compatibility
- [x] **2.** Config Server, @RefreshScope, Spring Cloud Bus; externalized config and 12-factor app
- [x] **3.** Service discovery — client-side vs server-side; Eureka (registration, heartbeats, self-preservation) + Spring Cloud LoadBalancer
- [x] ⭐ **4.** Spring Cloud Gateway — routes, predicates, filters, rate limiting, auth; API Gateway vs Backend-for-Frontend
- [x] **5.** OpenFeign vs HTTP interface clients
- [ ] **6.** Distributed tracing — Micrometer Tracing + Zipkin / OpenTelemetry; centralized logging, correlation IDs
- [ ] **7.** On Kubernetes: Eureka/Config Server vs K8s Services/ConfigMaps/Secrets

---

### 9. Spring Testing (ID: Test)

**Fundamentals**
- [ ] **1.** Testing pyramid — unit vs integration vs E2E
- [ ] **2.** JUnit 5 — lifecycle, @ParameterizedTest, @Nested, assertions
- [ ] **3.** Mockito — @Mock vs @Spy vs @InjectMocks, verify, captors, void methods

**Spring Boot testing**
- [ ] ⭐ **4.** @SpringBootTest vs slices (@WebMvcTest, @DataJpaTest, @JsonTest, @RestClientTest); TestContext caching, cost of @DirtiesContext
- [ ] ⭐ **5.** @MockitoBean / @MockitoSpyBean vs plain Mockito; @MockBean removed
- [ ] **6.** Testing the web layer — MockMvc / MockMvcTester vs RANDOM_PORT with RestTestClient / WebTestClient
- [ ] **7.** Security testing — @WithMockUser, jwt(), csrf()

**Integration testing**
- [ ] ⭐ **8.** Testcontainers vs H2; @ServiceConnection, @DynamicPropertySource
- [ ] **9.** WireMock / MockRestServiceServer
- [ ] **10.** @Transactional in tests — rollback and pitfalls

**Microservice testing**
- [ ] **11.** Contract testing — Spring Cloud Contract / Pact; backward compatibility

---
