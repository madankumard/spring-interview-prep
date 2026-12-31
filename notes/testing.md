# Spring Testing — Notes

## Test 1 — Testing pyramid — unit vs integration vs E2E

**Answer:**
- The **testing pyramid** says to write **many fast unit tests** at the bottom, **fewer integration tests** in the middle, and **only a few end-to-end tests** at the top.
  - The higher a test sits, the more real parts it runs, so it is **slower, more brittle and harder to debug**, but it proves more about the real system.

- A **unit test** checks one class with its dependencies replaced by mocks, an **integration test** checks that a few real parts work together (Spring context, database, HTTP), and an **end-to-end (E2E) test** sends a request through the whole running system like a real user would.

- The other names you hear, like **smoke, regression, contract or load tests**, are not extra layers.
  - They describe **why** a test is run or **what** it checks, and they are built from the same unit, integration or E2E techniques.

**Key points:**
- **Unit test:**
  - One class, no Spring context, no database, runs in **milliseconds**.
  - In ShopLite, `OrderPlacementSaga` is tested with mocked `ProductCatalog`, `OrderService` and `PaymentGateway`, and the test checks that a declined payment cancels the order.
```java
when(paymentGateway.charge(any(), any())).thenThrow(new PaymentDeclinedException("declined"));
assertThatThrownBy(() -> saga.placeOrder(request)).isInstanceOf(PaymentDeclinedException.class);
verify(orderService).markCancelled(orderId);
```

- **Integration test:**
  - Real parts working together, usually with a **Spring test slice** or a full context.
  - Examples are a `@DataJpaTest` against a real **Postgres in Testcontainers**, or a `@WebMvcTest` that runs the real controller, JSON mapping and validation.
  - Some teams call the narrow ones (one slice) **component tests**.

- **End-to-end test:**
  - The **whole system** is started (gateway, services, databases), and the test calls it from outside.
  - In ShopLite, that's placing an order through `http://localhost:8080` and checking that the stock went down in product-service.
  - They catch wiring problems no other test sees, but they are **slow and flaky**, so keep only a few for the **most important user journeys**.

- **Tests named by purpose:**
  - A **smoke test** is a tiny, quick check right after a deployment that the app is alive and the main path works, like `GET /actuator/health` and one product read.
  - A **regression test** is any test that is run again after a change, so a bug that was fixed doesn't come back.
  - An **acceptance test** checks a business requirement, often written with the product owner, for example "a declined payment releases the stock".

- **Tests named by what they check:**
  - A **contract test** checks that a provider and its consumer agree on the API, for example that product-service's `POST /reservations` still returns what order-service expects (Test 11).
  - **Performance and load tests** measure speed and behaviour under many users, and **security tests** look for holes like missing authorization.

- **Why the pyramid shape:**
  - A failing unit test points straight at the broken class, and thousands of them run in seconds on every build.
  - A failing E2E test only says "something in the chain broke".
  - The opposite shape, mostly E2E tests, is called the **ice-cream cone** anti-pattern: slow builds and tests nobody trusts.

**Follow-ups:**

### Q: How many types of tests are there?
- There is no fixed number, because the names come from **two different questions**.
  - The **scope** question (how much of the system runs) gives unit, integration and end-to-end.
  - The **purpose** question (why it runs) gives smoke, regression, acceptance, contract, performance and security tests.

- So one test can have **two names**: a test that places one order through the gateway after a deploy is both an **E2E test** (scope) and a **smoke test** (purpose).

---

### Q: What is the difference between a unit test and an integration test in Spring?
- A **unit test** creates the class with `new` (or Mockito's `@InjectMocks`) and **never starts a Spring context**.
  - An **integration test** lets Spring build the beans, with `@SpringBootTest` for the whole app or a **slice** like `@WebMvcTest` or `@DataJpaTest` for one layer.

- The rule of thumb: if the test needs Spring's behaviour (transactions, JSON mapping, security filters, SQL), it is an integration test.
  - If it only checks your own logic, keep it a unit test.

---

### Q: What is the testing trophy, and is the pyramid still right for microservices?
- The **testing trophy** (from Kent C.
  - Dodds) puts **integration tests** in the largest part instead of unit tests, because they give the most confidence per test.
  - For microservices, many teams agree: most bugs sit in the **wiring** (HTTP, JSON, database, security), and a small service has little logic to unit-test.

- Both shapes agree on the top: **few E2E tests**.
  - Between services, **contract tests** replace most E2E tests, because they check each service's API on its own build, without starting the whole system.

## Test 2 — JUnit 5 — lifecycle, @ParameterizedTest, @Nested, assertions

**Answer:**
- **JUnit 5** (JUnit Jupiter) is the standard Java test framework, and Spring Boot's test starter brings it along with **AssertJ** and **Mockito**.
  - A test is a method annotated with `@Test`, and JUnit creates a **new instance of the test class for every test method**, so tests don't share state by accident.

- The **lifecycle annotations** run setup and cleanup code: `@BeforeEach` / `@AfterEach` run around **every** test, and `@BeforeAll` / `@AfterAll` run **once per class** and must be `static`.
  - `@ParameterizedTest` runs one test method with **many inputs**, and `@Nested` groups related tests in inner classes.

- **Assertions** check the result: JUnit has `assertEquals`, `assertThrows` and `assertAll`, but most Spring projects use **AssertJ** (`assertThat(...)`), because it reads like a sentence and gives clearer failure messages.

**Key points:**
- **Lifecycle order:**
  - JUnit runs `@BeforeAll` **once** before the first test and `@AfterAll` **once** after the last one.
  - In between, every single test goes through the same four steps.
```
@BeforeAll                 once, before all tests (static)

  test 1:  new test-class instance → @BeforeEach → @Test → @AfterEach
  test 2:  new test-class instance → @BeforeEach → @Test → @AfterEach
  test 3:  ...

@AfterAll                  once, after all tests (static)
```

- **Which one to use:**
  - Put **cheap objects** in `@BeforeEach`, so every test starts with a fresh, clean copy.
  - Use `@BeforeAll` only for **expensive setup that tests only read**, because one test changing it would affect all the others.
```java
@BeforeEach
void createGateway() {
    gateway = new FakePaymentGateway(new BigDecimal("300.00"));   // fresh for every test
}
```

- **@ParameterizedTest** replaces copy-pasted tests that differ only in the input.
  - The values come from a **source**: `@ValueSource` for one simple value, `@CsvSource` for several columns, `@MethodSource` for objects built in code, and `@EnumSource` for enum constants.
  - Each input shows up as its **own test** in the report, so you see exactly which value failed.
```java
@ParameterizedTest(name = "{0} is declined")
@CsvSource({"300.01, ORD-2", "498.00, ORD-3"})
void declinesAmountsAboveTheLimit(BigDecimal amount, String reference) { ... }
```

- **@Nested** inner classes group tests by situation, like "retries" and "does not retry" for ShopLite's retry rule.
  - The inner class is **non-static**, so it can use the outer class's fields, and the outer `@BeforeEach` runs before the inner one.
  - Together with **`@DisplayName`**, the test report reads like a specification.

- **Testing exceptions:**
  - JUnit's `assertThrows` **returns the exception**, so you can check its fields next.
  - AssertJ's `assertThatThrownBy` does the same check in one fluent chain.
```java
assertThatThrownBy(() -> gateway.charge("ORD-2", new BigDecimal("300.01")))
        .isInstanceOf(PaymentDeclinedException.class)
        .hasMessageContaining("exceeds sandbox limit");
```

- **assertAll** runs **every** check in the group and reports all failures together, instead of stopping at the first one.
  - That's useful when one result has several fields to verify.

- **Boundary values** are the most valuable inputs: for a limit of 300.00, test 299.99, **300.00 exactly** and 300.01.
  - A `>` written as `>=` is a classic bug that only the exact boundary catches.

**Follow-ups:**

### Q: What changed from JUnit 4 to JUnit 5?
- The annotations were renamed: `@Before` became **`@BeforeEach`**, `@BeforeClass` became **`@BeforeAll`**, `@Ignore` became **`@Disabled`**, and `@RunWith` became **`@ExtendWith`**.
  - Test classes and methods no longer need to be `public`.

- JUnit 5 added **parameterized tests**, **nested tests**, **display names** and `assertThrows` as built-in features.
  - **Spring Boot 4** uses **JUnit 6** (the next version of the Jupiter API), which keeps the same annotations, so JUnit 5 tests run unchanged.

---

### Q: Why is the test instance recreated for every test method?
- It keeps tests **independent**: a field changed by one test can't affect the next one, so tests can run in **any order** and still pass.
  - That's the default, `@TestInstance(Lifecycle.PER_METHOD)`.

- With **`@TestInstance(Lifecycle.PER_CLASS)`**, JUnit uses one instance for the whole class, so `@BeforeAll` methods can be non-static.
  - Use it rarely, because shared state between tests is the most common cause of tests that fail only sometimes.

---

### Q: JUnit assertions or AssertJ?
- Both work, but **AssertJ** is the common choice in Spring projects: `assertThat(receipt).startsWith("FAKE")` reads left to right, the IDE suggests the right checks after the dot, and failure messages show the actual value.

- JUnit's own assertions are still useful for **`assertAll`** and **`assertThrows`**.
  - Don't mix both styles within one check, but using both in one project is normal.

## Test 3 — Mockito — @Mock vs @Spy vs @InjectMocks, verify, captors, void methods

**Answer:**
- **Mockito** replaces a class's dependencies with **test doubles**, so a unit test checks only that one class.
  - In ShopLite, `OrderPlacementSaga` is tested without product-service, a database or a payment provider: its `ProductCatalog`, `OrderService` and `PaymentAttemptService` are mocks.

- A **`@Mock`** is a fake object whose methods do nothing and return empty values (`null`, `0`, empty lists) until you **stub** them with `when(...).thenReturn(...)`.
  - A **`@Spy`** wraps a **real object**: its real methods run, but you can still verify calls or stub single methods.
  - **`@InjectMocks`** creates the class under test and passes the mocks and spies into its constructor.

- After the call, **`verify`** checks that a dependency was called, how often and with which arguments.
  - An **`ArgumentCaptor`** records the argument so you can inspect it, and **void methods** are stubbed with `doThrow(...).when(mock).method()`, because `when(...)` needs a return value.

**Key points:**
- **The setup:**
  - `@ExtendWith(MockitoExtension.class)` makes Mockito create the annotated fields before every test.
  - No Spring context is started, so the test runs in milliseconds.
```java
@ExtendWith(MockitoExtension.class)
class OrderPlacementSagaTest {
    @Mock ProductCatalog productCatalog;
    @Mock OrderService orderService;
    @Spy PaymentGateway paymentGateway = new FakePaymentGateway(new BigDecimal("300.00"));
    @InjectMocks OrderPlacementSaga saga;
}
```

- **Stubbing** says what a mock returns for this test: `when(orderService.createPlacedOrder(any(), any(), any())).thenReturn(order)`.
  - **Argument matchers** like `any()`, `eq(...)` and `startsWith(...)` match arguments loosely.
  - If one argument uses a matcher, **all of them must**, so a fixed value is wrapped in `eq(...)`.

- **Mock vs spy in ShopLite:**
  - The catalog and order service are **mocks**, because the test decides what they answer.
  - The payment gateway is a **spy on the real `FakePaymentGateway`**, so the real rule "decline above 300.00" decides the outcome, and the test can still `verify(paymentGateway).charge("ORD-42", ...)`.

- **verify** checks behaviour that has no return value, which is the main point for an orchestrator like the saga.
  - `never()`, `times(2)` and `verifyNoInteractions(...)` check what must **not** happen, and `inOrder(...)` checks the **order** of the steps.
```java
verify(orderService).markCancelled(42L);              // void method: verify is the only way to check it
verify(productCatalog, never()).release(any());       // the outbox does the release, not the saga
verifyNoInteractions(paymentGateway);                 // a failed step 2 never charges
```

- **ArgumentCaptor** grabs a value the class created **inside** the method, which the test can't know in advance.
  - The saga makes a random `reservationId`, and the captor proves that the **same** ID went to `reserve` and then to `release`.
```java
verify(productCatalog).reserve(reservationId.capture(), any());
verify(productCatalog).release(reservationId.getValue());
```

- **Void methods:**
  - `when(mock.release(id))` doesn't compile, because `release` returns nothing.
  - The `do...` family puts the action first: `doThrow(...)`, `doNothing()`, `doAnswer(...)`.
```java
doThrow(new ProductCatalogUnavailableException(cause)).when(productCatalog).release(any());
```

**Follow-ups:**

### Q: When do you use a spy instead of a mock?
- Use a **spy** when you want the **real behaviour** of an object but still need to verify a call or replace **one** method.
  - In ShopLite, the spy on `FakePaymentGateway` keeps the real decline rule.

- Spies should be rare.
  - If a test has to stub half of a real object, that object is doing too much.
  - With spies, use `doReturn(x).when(spy).method()`, because `when(spy.method())` **calls the real method** while stubbing it.

---

### Q: What is strict stubbing, and what is UnnecessaryStubbingException?
- With `MockitoExtension`, Mockito runs in **strict stubs** mode: a stub that the test **never uses** fails the test with `UnnecessaryStubbingException`.
  - This keeps tests honest, because a leftover stub often means the code no longer takes the path the test thinks it does.

- The fix is to remove the unused stub, not to switch strictness off.
  - Use `lenient().when(...)` only for a stub shared by many tests that some of them really don't need.

---

### Q: How does @InjectMocks choose where to inject?
- It tries **constructor injection** first, using the biggest constructor and matching the mocks **by type**.
  - If that isn't possible, it falls back to setters and then fields.

- It **fails silently**: if a dependency has no matching mock, it simply gets `null`, and the test later crashes with a `NullPointerException`.
  - With **constructor injection** in production code, you can also skip `@InjectMocks` and call `new OrderPlacementSaga(catalog, orderService, gateway, attempts)` yourself, which makes a missing mock a compile error.

---

### Q: Should you mock everything, including entities and value objects?
- No.
  - Mock the **collaborators that do I/O or have their own logic** (repositories, HTTP clients, other services), and use **real objects** for simple data like records and DTOs.
  - ShopLite's test builds a real `PlaceOrderRequest` and real `ReservedProduct` records.

- Mocking a JPA **entity** is acceptable when it can't be built easily, like `Order`, whose ID is generated by the database.
  - But **don't mock the class under test**, and avoid mocking types you don't own, like `RestClient`, because those tests pass while the real library behaves differently.

## Test 4 — @SpringBootTest vs slices (@WebMvcTest, @DataJpaTest, @JsonTest, @RestClientTest); TestContext caching, cost of @DirtiesContext

**Answer:**
- **`@SpringBootTest`** starts the **whole application context**:
  - Every bean, every auto-configuration, the database, security and HTTP clients.
  - It is the closest thing to the real app, but it is **slow** and needs all the infrastructure, so you keep only a few of these tests.

- A **test slice** starts only **one layer** of the app.
  - `@WebMvcTest` loads controllers and MVC, `@DataJpaTest` loads JPA and repositories, `@JsonTest` loads Jackson, and `@RestClientTest` loads a REST client with a fake server.
  - Every other bean is left out, so the test starts in well under a second and fails only because of that layer.

- Spring's **TestContext framework caches** every context it starts and **reuses** it for every test class with the **same configuration**.
  - That is why the first Spring test is slow and the next ones are fast.
  - **`@DirtiesContext`** throws a context away, so the next class has to start a new one, and that makes the whole suite slower.

**Key points:**
- **Choose by what you test:**
  - The JSON shape → `@JsonTest`; a controller's status codes, validation and error bodies → `@WebMvcTest`; queries and mappings → `@DataJpaTest`; the wiring of all layers together → `@SpringBootTest`.
  - In ShopLite, `TokenResponseJsonTest` checks that order-service can read auth-service's token body, without starting a web server or a database.
```java
@JsonTest
class TokenResponseJsonTest {
    @Autowired JacksonTester<TokenResponse> json;

    @Test
    void readsTheTokenResponseOfAuthService() throws Exception {
        TokenResponse token = json.parseObject("""
                { "access_token": "eyJ...", "token_type": "Bearer", "expires_in": 900 }""");
        assertThat(token.expiresIn()).isEqualTo(900);
    }
}
```

- **A slice uses Boot's real configuration of that layer.**
  - `@JsonTest` gives you the same `JsonMapper` that Boot builds for the app, with `spring.jackson.*` properties and registered modules.
  - A plain `new JsonMapper()` in a test can behave differently from production, so the test could pass while the app fails.

- **What a slice includes:**
  - Each slice has a list of the auto-configurations and bean types it loads.
  - `@WebMvcTest` takes `@Controller`, `@ControllerAdvice`, filters and `WebMvcConfigurer`, but **not** `@Service` or `@Repository`.
  - The beans a controller needs are replaced with **`@MockitoBean`** (Test 5).

- **Slices in Boot 4:**
  - Most slice annotations moved into **per-technology test modules**, for example `spring-boot-webmvc-test` for `@WebMvcTest` and `spring-boot-data-jpa-test` for `@DataJpaTest`.
  - You add the matching `spring-boot-starter-<tech>-test` dependency, and the packages changed (e.g. `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`).
  - `@JsonTest` still lives in `spring-boot-test-autoconfigure`.

- **Context caching:**
  - The **cache key** is the whole test configuration: the annotation, the classes it loads, the active profiles, the `properties`, and every `@MockitoBean`.
  - In ShopLite, `OrderResponseJsonTest` and `TokenResponseJsonTest` have the same `@JsonTest` setup, so Spring starts **one** context and both classes use it.
  - Adding `@JsonTest(properties = "...")` to one of them makes a **second** context.

- **`@DirtiesContext`** is only for a test that really **breaks shared state**, like one that changes a singleton bean or stops a scheduler.
  - Every use means one more context start, which can be several seconds for a `@SpringBootTest`.
  - Usually there is a better fix, such as resetting the state in `@AfterEach` or not changing a shared bean at all.

**Follow-ups:**

### Q: Why does a test suite get slow even though each test is small?
- Usually because it starts **too many contexts**.
  - Each test class with a slightly different `@MockitoBean` set, a different `properties` value or a different profile gets its **own** context, and so does every class after a `@DirtiesContext`.

- The fix is to keep the configurations **the same**: put the shared mocks and properties in one **base class** or one meta-annotation that many tests use.
  - Turning on `DEBUG` logging for `org.springframework.test.context.cache` shows the cache statistics with `missCount`, which is the number of contexts started.

---

### Q: Isn't @SpringBootTest enough for everything?
- It works, but you pay for it in **speed** and in **clarity**.
  - A full context needs the database, the config and every external client, and when it fails you first have to find **which layer** broke.

- A good mix is many **unit tests**, a slice test for each layer that has its own rules (JSON, web, JPA), and a few `@SpringBootTest` tests that check the **wiring** end to end.
  - That is the testing pyramid from Test 1.

---

### Q: What do microservice tests need that a monolith doesn't?
- Every Spring test reads `application.yaml`, so in ShopLite it would try to **import config from the config-server** and **register with Eureka**.
  - A test `application.yaml` in `src/test/resources` replaces the main one and turns both off with `spring.cloud.config.enabled: false` and `eureka.client.enabled: false`.

- Without it, the context stops with a config-server connection error.
  - Even when the slice doesn't use the config, Boot reads the properties before it decides which beans to create.

## Test 5 — @MockitoBean / @MockitoSpyBean vs plain Mockito; @MockBean removed

**Answer:**
- Plain Mockito's **`@Mock`** creates a mock that lives only in the **test class**: you pass it into the object yourself, and Spring never sees it.
  - **`@MockitoBean`** puts a Mockito mock into the **Spring application context** of the test, as a bean, so Spring injects it into the controller or service that needs it.

- **`@MockitoSpyBean`** takes a **real bean** that the context already created and wraps it in a **spy**.
  - The real code runs, but the test can verify calls or stub single methods.
  - Both annotations come from **Spring Framework 6.2+** (package `org.springframework.test.context.bean.override.mockito`).

- Spring Boot's old **`@MockBean`** and **`@SpyBean`** were deprecated in Boot 3.4 and are **removed in Boot 4**.
  - The replacements do the same job, but they are part of Spring's own test framework, so they also work without Boot.

**Key points:**
- **Plain Mockito for unit tests, `@MockitoBean` for Spring tests:**
  - `OrderPlacementSagaTest` (Test 3) starts no context, so `@Mock` and `@InjectMocks` are enough.
  - `ProductControllerTest` is a `@WebMvcTest` slice, where Spring creates the controller, so its `ProductService` must be a **bean** or the context can't start.
```java
@WebMvcTest(ProductController.class)
class ProductControllerTest {
    @Autowired MockMvcTester mvc;
    @MockitoBean ProductService productService;           // bean in the slice, injected into ProductController
    @MockitoBean StockReservationService reservations;
}
```

- **It replaces or adds a bean:**
  - If the context already has a bean of that type, `@MockitoBean` **replaces** it.
  - If not, as in a slice that never loads services, it **adds** one.
  - ShopLite's test also mocks `JwtDecoder`: `SecurityConfig` calls `.jwt()`, which needs a decoder, and the mock means the test never fetches auth-service's JWKS keys.

- **Stubbing and verifying are normal Mockito:**
  - `given(productService.getProductDetails(4L)).willReturn(details)` decides the answer.
  - `verifyNoInteractions(productService)` proves a request without a token was rejected by security **before** it reached the service.

- **Mocks are reset after every test:**
  - Spring resets every `@MockitoBean` after each test method, so a stub from one test never leaks into the next.
  - This matters because the **context is cached** and the same mock object is reused by every test in it.

- **`@MockitoSpyBean` needs a real bean to wrap.**
  - It's used when the real behaviour is fine, but the test wants to check that it was called, for example that the custom `RestAuthenticationEntryPoint` answered the 401.
  - If no bean of that type exists, the context fails to start.
```java
@MockitoSpyBean RestAuthenticationEntryPoint entryPoint;
// ...
verify(entryPoint).commence(any(), any(), any());
```

**Follow-ups:**

### Q: Why was @MockBean replaced?
- `@MockBean` was a **Boot** feature built on its own bean post-processor.
  - Spring Framework 6.2 added a general **bean override** mechanism with `@TestBean`, `@MockitoBean` and `@MockitoSpyBean`, so the feature now lives in Spring itself.

- Boot then deprecated its version in 3.4 and **removed** it in 4.0.
  - Migrating is mostly renaming: `@MockBean` → `@MockitoBean`, `@SpyBean` → `@MockitoSpyBean`, with the new package.

---

### Q: What happens if you use @Mock instead of @MockitoBean in a @WebMvcTest?
- The `@Mock` field exists only in the test class, so the slice's context **has no `ProductService` bean**.
  - Spring can't create `ProductController`, and the context fails with **"No qualifying bean of type ProductService"**.

- The rule: if **Spring** builds the object under test, its dependencies must be **beans** (`@MockitoBean`).
  - If **you** build it with `new`, plain `@Mock` is right and faster.

---

### Q: Why can many @MockitoBean fields make a test suite slow?
- The set of `@MockitoBean` fields is part of the **context cache key** (Test 4).
  - Two test classes that mock different beans get **two different contexts**, and each one has to start.

- Keep the mock sets **the same** across tests of a layer, for example in a shared base class.
  - Since Spring 6.2.2 you can also put `@MockitoBean(types = {...})` on a **class or meta-annotation**, so many tests share one exact set.

---

### Q: What is @TestBean?
- `@TestBean` replaces a bean with an object returned by a **static factory method** in the test class.
  - You use it when you want a **real fake** instead of a Mockito mock, for example a fixed `Clock`.
```java
@TestBean Clock clock;
static Clock clock() { return Clock.fixed(Instant.parse("2026-12-29T10:00:00Z"), ZoneOffset.UTC); }
```

## Test 6 — Testing the web layer — MockMvc / MockMvcTester vs RANDOM_PORT with RestTestClient / WebTestClient

**Answer:**
- **MockMvc** tests the web layer **without a server**.
  - It builds a fake request object in memory and passes it straight through the filters, Spring Security and the `DispatcherServlet` to the controller.
  - It is fast and is usually used in a `@WebMvcTest` slice with mocked services.
  - **`MockMvcTester`** (Spring 6.2+) is the AssertJ version of MockMvc, so checks read like `assertThat(mvc.get().uri(...)).hasStatusOk()`.

- **`@SpringBootTest(webEnvironment = RANDOM_PORT)`** starts the **whole app** on a real embedded **Tomcat** on a free port.
  - The test client then sends **real HTTP** requests over the network to it.
  - It's slower, but it tests what MockMvc can't: the real server, real HTTP headers, real serialization and the real database.

- **`RestTestClient`** (Spring 7) is the test client for **Spring MVC** apps, and **`WebTestClient`** is the one for **WebFlux** apps like ShopLite's gateway.
  - Both have the same fluent style: `get().uri(...).exchange().expectStatus().isOk()`.
  - `TestRestTemplate` is the older option.

**Key points:**
- **MockMvcTester in a slice** checks the controller's web rules: the status, the JSON or XML body, headers, validation and API versions.
  - In ShopLite, `ProductControllerTest` checks that `API-Version: 2` returns the price with its currency, and that version 1 carries `Deprecation` and `Sunset` headers.
```java
assertThat(mvc.get().uri("/api/products/{id}", 4L).header("API-Version", "2"))
        .hasStatusOk()
        .bodyJson()
        .isLenientlyEqualTo("""
                { "price": { "amount": 249.00, "currency": "USD" } }""");
```

- **Validation is tested before the service:**
  - A lowercase currency (`?currency=usd`) breaks the `@Pattern` on the request parameter.
  - MockMvc shows a `400` problem+json, and `verifyNoInteractions(productService)` proves the request never reached the service.

- **RANDOM_PORT and RestTestClient:**
  - `@AutoConfigureRestTestClient` builds a client bound to `http://localhost:<random port>`.
  - `ProductApiIntegrationTest` reads product 4, which Flyway seeded into a **real PostgreSQL** container, through Tomcat, Spring Security, the controller, the service, Hibernate and the database.
```java
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class ProductApiIntegrationTest {
    @Autowired RestTestClient client;

    @Test
    void readsASeededProductThroughTheWholeStack() {
        client.get().uri("/api/products/{id}", 4).exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.name").isEqualTo("27-inch Monitor");
    }
}
```

- **What only the real server catches:**
  - Startup settings like the **JVM time zone**.
  - In ShopLite, PostgreSQL 18 rejects `Asia/Calcutta`, and only the RANDOM_PORT test found that `main()` isn't run in tests.
  - Others are real response headers (`WWW-Authenticate: Bearer resource_metadata=...`) and problems in Hibernate mappings or SQL.

- **No transaction rollback across HTTP:**
  - With RANDOM_PORT, the server handles the request in **another thread**, so `@Transactional` on the test can't roll back what the request wrote.
  - Tests must clean up their own data or use data that doesn't conflict (Test 10).

- **Choosing:** use many fast **MockMvc slice tests** for the web rules of each endpoint, and a few **RANDOM_PORT tests** for the main paths through the whole service.

**Follow-ups:**

### Q: MockMvc vs MockMvcTester?
- Both run the same request in memory.
  - **MockMvc** uses `perform(get(...)).andExpect(status().isOk())` with Hamcrest-style matchers.
  - **MockMvcTester** wraps it in **AssertJ**: `assertThat(mvc.get().uri(...)).hasStatusOk().bodyJson()...`, which is easier to read and gives better failure messages.

- In Boot, both are auto-configured in `@WebMvcTest` (`MockMvcTester` when AssertJ is on the classpath).
  - New tests usually use `MockMvcTester`, and existing `MockMvc` tests keep working.

---

### Q: RestTestClient, WebTestClient or TestRestTemplate?
- **`RestTestClient`** is new in Spring 7 and is meant for **Spring MVC** apps.
  - It can call a running server, or bind directly to `MockMvc` without a server.
  - **`WebTestClient`** does the same for **WebFlux** apps, and it also works against any running server.

- **`TestRestTemplate`** is the older `RestTemplate`-based client.
  - It still works, but `RestTemplate` is in maintenance mode, so new tests use `RestTestClient`.

---

### Q: Why does MockMvc not test everything?
- It skips the **servlet container**.
  - Tomcat's own behaviour, like its error pages, connection limits, compression and real header encoding, never runs.
  - Filters registered only in the container, and anything that needs a real socket, are also missed.

- It also runs in the **same thread** as the test, which can hide problems such as a missing transaction or a thread-local `SecurityContext` that works only because the test set it up.
  - The RANDOM_PORT test runs the request on a **server thread**, as production does.

## Test 7 — Security testing — @WithMockUser, jwt(), csrf()

**Answer:**
- **`spring-security-test`** lets a test act as a **logged-in user** without a real login or a real token.
  - The filter chain and your URL rules still run for real, so the test proves who gets **401**, who gets **403** and who gets through.

- **`@WithMockUser`** puts a simple user with a username and roles or authorities into the security context.

- **`jwt()`** is added to one MockMvc request and makes it look as if it carried a valid JWT, with the claims and authorities you choose.
  - No real token is signed or checked.
  - For a **resource server** like ShopLite's services, `jwt()` is the better fit, because the code sees the same kind of logged-in user (`JwtAuthenticationToken`) as in production.

- **`csrf()`** adds a valid CSRF token to a request.
  - You only need it when CSRF protection is **on**, which is typical for apps with **session cookies** and HTML forms.
  - ShopLite's APIs are stateless and send the JWT in the `Authorization` header, so CSRF is **off** and the tests don't use `csrf()`.

**Key points:**
- **Test the rules, not the framework:**
  - For each protected endpoint, test **no token → 401**, **wrong permission → 403** and **right permission → success**.
  - In ShopLite, the important one is the Saga compensation: `DELETE /api/products/reservations/{id}` must accept order-service's **service token** with `stock:release`, and must refuse a clerk's token that only has `order:create`.
```java
assertThat(mvc.delete().uri("/api/products/reservations/{id}", id)
        .with(jwt().jwt(token -> token.subject("clerk"))
                .authorities(new SimpleGrantedAuthority("order:create"))))
        .hasStatus(HttpStatus.FORBIDDEN);
verifyNoInteractions(reservations);     // denied before the controller ran
```

- **`jwt().authorities(...)` skips your claim mapping:**
  - When you give the authorities directly, the app's `JwtAuthenticationConverter` (built from `authorities-claim-name` and `authority-prefix`) is never used.
  - To test that mapping as well, put the claim in the token the way auth-service writes it, and let the **app's converter** turn it into authorities.
```java
.with(jwt().jwt(token -> token.claim("authorities", List.of("ROLE_SERVICE", "stock:release")))
        .authorities(token -> jwtAuthenticationConverter.convert(token).getAuthorities()))
```

- **`@WithMockUser`** is short for tests where only the authorities matter: `@WithMockUser(authorities = "product:write")` on a test method lets an admin delete a product.
  - Its authentication is a `UsernamePasswordAuthenticationToken`, not a JWT, so code that reads `@AuthenticationPrincipal Jwt` or token claims would get nothing.

- **`roles` vs `authorities`:**
  - `@WithMockUser(roles = "ADMIN")` creates the authority `ROLE_ADMIN`, which matches `hasRole("ADMIN")`.
  - `authorities = "product:write"` creates exactly that string, which matches `hasAuthority("product:write")`.
  - Mixing them up is a common reason for an unexpected 403 in tests.

- **CSRF as a regression check:**
  - The admin test sends a `DELETE` **without** `csrf()` and expects 204.
  - If someone switches CSRF back on, this test fails right away, instead of every API client failing in production with 403.

**Follow-ups:**

### Q: @WithMockUser or jwt() — which one for a JWT resource server?
- Use **`jwt()`**.
  - It creates the same `JwtAuthenticationToken` as the real resource-server filter, with a subject, claims and authorities.
  - Code that reads the token, like an audit field taken from `sub`, behaves as in production.

- `@WithMockUser` is fine for plain authority checks and for apps with form or session login.
  - For OAuth2 login apps there is also `oidcLogin()`, and for opaque tokens there is `opaqueToken()`.

---

### Q: Why doesn't the test need a real token from auth-service?
- The test checks **authorization rules** in product-service, not token signing.
  - `jwt()` puts an already-authenticated token into the request, so the `BearerTokenAuthenticationFilter` and the `JwtDecoder` are never asked to validate anything.

- **Signature checks, issuer and audience** are tested separately: either with a real token in an end-to-end test, or with a test that signs its own JWT with a test key and gives the decoder that public key.

---

### Q: When do you need csrf() in a test?
- When the app keeps the login in a **session cookie** and CSRF protection is on.
  - Then every `POST`, `PUT`, `PATCH` and `DELETE` without a valid CSRF token gets **403**, even for a logged-in user, so tests add `.with(csrf())`.

- Stateless APIs with **Bearer tokens** usually turn CSRF off, because a browser never adds the `Authorization` header to a forged cross-site request on its own.
  - That is why ShopLite's `SecurityConfig` disables it.

## Test 8 — Testcontainers vs H2; @ServiceConnection, @DynamicPropertySource

**Answer:**
- **H2** is an in-memory database that starts in milliseconds, but it is **not** the database production uses.
  - It only imitates PostgreSQL: SQL functions, locking, types, constraints and error codes differ.
  - So a test can pass on H2 while the same code or migration fails on Postgres.

- **Testcontainers** starts the **real database** (here `postgres:18`, the same image as `compose.yaml`) in a Docker container for the test and removes it afterwards.
  - The tests then run the real Flyway migrations, real SQL and real locks, which is why it has become the standard choice for repository and integration tests.

- **`@ServiceConnection`** on a container bean tells Boot to take the container's **random host, port, username and password** and configure the datasource from them, with no properties to write.
  - **`@DynamicPropertySource`** is the older, general way: a static method that registers property values (like `spring.datasource.url`) once the container is running.
  - You still need it for settings Boot has no service connection for.

**Key points:**
- **The setup in ShopLite:**
  - One `@TestConfiguration` declares the container as a bean with `@ServiceConnection`, and every test that needs a database imports it.
  - Boot starts the container before the `DataSource`, and Flyway migrates it like a real environment.
```java
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:18");
    }
}
```

- **`@DataJpaTest` on the real database:**
  - The JPA slice loads entities, repositories, Hibernate, the datasource and Flyway, but no web layer.
  - In ShopLite, `StockReservationServiceTest` imports the real `StockReservationService` into the slice and checks idempotent reserve and release against Postgres.
  - Since Boot 3.4, `@DataJpaTest` **doesn't replace** a datasource that comes from `@ServiceConnection` with an embedded one, so no `@AutoConfigureTestDatabase(replace = NONE)` is needed.
```java
@DataJpaTest
@Import({TestcontainersConfiguration.class, StockReservationService.class, AppConfig.class})
class StockReservationServiceTest { ... }
```

- **What the real database showed:**
  - Hibernate's PostgreSQL dialect turns `@Lock(PESSIMISTIC_WRITE)` into `select ... for no key update`, a Postgres-only lock mode.
  - The `V2` seed calls `setval(...)`, the migrations use `TIMESTAMP WITH TIME ZONE`, `UUID` and check constraints, and PostgreSQL 18 refuses the legacy JVM time zone `Asia/Calcutta`.
  - H2 handles all of these differently or not at all.

- **`flush()` and `clear()` with `TestEntityManager`:**
  - Inside one test transaction, Hibernate keeps changes in memory and returns the same objects again.
  - `flush()` sends the SQL to Postgres, so constraints are checked, and `clear()` empties the persistence context, so the next read really loads the row.
  - Without them, a test may only check Hibernate's memory, not the database.

- **Each `@DataJpaTest` rolls back:**
  - The slice is `@Transactional`, so every test's changes are undone at the end and the next test sees the seeded stock again (50 for product 1).
  - The downside is that code that needs **real commits**, like two concurrent requests, can't be tested this way (Test 10).

- **`@DynamicPropertySource` for anything else:** when a value isn't covered by a service connection, for example a custom property that must point at a container, register it yourself.
```java
@Container
static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

@DynamicPropertySource
static void databaseProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", postgres::getUsername);
    registry.add("spring.datasource.password", postgres::getPassword);
}
```

**Follow-ups:**

### Q: Isn't Testcontainers too slow compared to H2?
- The first container takes a second or two to start, and the tests themselves are about as fast as H2.
  - In ShopLite, the whole `StockReservationServiceTest` runs in under 2 seconds after the container is up.

- The real cost is **one container per Spring context**: every context with a different configuration starts its own.
  - Keeping test configurations the same, so contexts are reused, or sharing one static container across test classes keeps the number small.

---

### Q: When is H2 still fine?
- For quick experiments or when the code uses only **plain, portable JPA** and no database-specific SQL, H2 can be enough.
  - Some teams also use it where Docker isn't available on the build machine.

- As soon as you use native queries, database-specific types, locking or migrations written for Postgres, test against Postgres.
  - A test that runs against a different database mostly gives you false confidence.

---

### Q: @ServiceConnection or @DynamicPropertySource?
- Prefer **`@ServiceConnection`**: it is shorter and Boot knows every property the connection needs.
  - It supports common services like PostgreSQL, MySQL, Redis, Kafka, RabbitMQ, MongoDB and Elasticsearch.

- Use **`@DynamicPropertySource`** for values Boot can't derive, such as a WireMock URL, a custom `shoplite.*` property or a service without built-in support.
  - Since Spring 6.2, a **`DynamicPropertyRegistrar`** bean in a test configuration can do the same thing without a static method.

---

### Q: How do you keep tests from seeing each other's data?
- In `@DataJpaTest`, the automatic **rollback** after each test does it for you.
  - In tests that really commit, like RANDOM_PORT tests, each test cleans up after itself or uses **unique data**, for example a new random reservation ID per test.

- Restarting the container for every test would also work, but it's slow, so it's rarely done.

## Test 9 — WireMock / MockRestServiceServer

**Answer:**
- Both let you test code that **calls another HTTP service** without that service running.
  - **WireMock** starts a **real HTTP server** on a random port that answers with stubbed responses.
  - **`MockRestServiceServer`** sends no HTTP at all: it plugs into a `RestClient` or `RestTemplate` and answers requests in memory.

- **WireMock** tests the whole client path: the real HTTP client, connection and **read timeouts**, headers, Jackson, interceptors, and the retry and circuit breaker around the call.
  - It works with any client library, even one that isn't Spring's, so it's the usual choice for **integration tests** of a service's outgoing calls.

- **`MockRestServiceServer`** is part of Spring Test and works with **`@RestClientTest`**, a slice that loads only the client beans.
  - It's very fast and good for checking the **request mapping** (URL, method, headers, body) and the **response mapping**.
  - It can't show what the network does, like a timeout or a slow server, because no request ever leaves the JVM.

**Key points:**
- **WireMock with Spring Boot:**
  - The `wiremock-spring-boot` library starts one WireMock server per `@ConfigureWireMock` and writes its URL into the property you name.
  - In ShopLite, the `lb://product-service` base URL is replaced by the WireMock URL, so the real `ProductCatalog` calls the fake server.
```java
@SpringBootTest
@EnableWireMock({
        @ConfigureWireMock(name = "product-service",
                baseUrlProperties = "spring.http.serviceclient.product-service.base-url"),
        @ConfigureWireMock(name = "auth-service",
                baseUrlProperties = "spring.http.serviceclient.auth-service.base-url")
})
class ProductCatalogWireMockTest {
    @InjectWireMock("product-service")
    private WireMockServer productService;
}
```

- **Stub, call, verify:**
  - `stubFor` says what the fake server answers, the test calls the real code, and `verify` checks what was really sent.
  - Verifying the request matters as much as checking the result, because it catches wrong JSON field names and missing headers.
```java
productService.stubFor(post("/api/products/reservations").willReturn(okJson("""
        [{"productId": 1, "name": "Wireless Mouse", "unitPrice": 24.99}]""")));
catalog.reserve(RESERVATION_ID, List.of(new StockReservationRequest.Line(1L, 2)));
productService.verify(postRequestedFor(urlEqualTo("/api/products/reservations"))
        .withHeader("Authorization", equalTo("Bearer customer-token"))
        .withRequestBody(equalToJson("""
                {"reservationId": "...", "items": [{"productId": 1, "quantity": 2}]}""")));
```

- **Failures that only WireMock can show:**
  - `withFixedDelay(1500)` against a read timeout of 1s gives a real **timeout**, so the test proves that the retry tries 3 times and then reports `ProductCatalogUnavailableException`.
  - **Scenarios** answer differently on each call (503, then 500, then 200), which proves that the retry recovers.
```java
productService.stubFor(post(RESERVATIONS).inScenario("flaky").whenScenarioStateIs(STARTED)
        .willReturn(serviceUnavailable()).willSetStateTo("second"));
productService.verify(3, postRequestedFor(urlEqualTo(RESERVATIONS)));
```

- **Shared state between tests:**
  - All tests in the class share one Spring context, so the circuit breaker and the cached service token live on from test to test.
  - Reset them in `@BeforeEach`, or failures of one test open the circuit for the next.
  - The WireMock stubs and request log are reset after each test automatically.
```java
@BeforeEach
void startFromAClosedCircuitAndNoCachedToken() {
    circuitBreakers.circuitBreaker("productService").reset();
    serviceTokens.invalidate();
}
```

- **`MockRestServiceServer` with `@RestClientTest`:**
  - The slice binds the mock server to the `RestClient.Builder`, so the client under test talks to it.
  - In Boot 4, the slice doesn't include the **HTTP service client** auto-configuration, so an `@HttpExchange` client also needs `HttpServiceClientPropertiesAutoConfiguration` and `HttpServiceClientAutoConfiguration` imported, or `spring.http.serviceclient.*` is ignored.
```java
@RestClientTest(properties = "spring.http.serviceclient.auth-service.base-url=http://auth-service")
@Import(AuthServiceClientConfig.class)
@ImportAutoConfiguration({HttpServiceClientPropertiesAutoConfiguration.class, HttpServiceClientAutoConfiguration.class})
class AuthTokenClientTest {
    @Autowired MockRestServiceServer server;

    void logsIn() {
        server.expect(requestTo("http://auth-service/api/auth/token"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, basicAuth))
                .andRespond(withSuccess(TOKEN_JSON, MediaType.APPLICATION_JSON));
        client.issueToken();
        server.verify();
    }
}
```

**Follow-ups:**

### Q: Why not just mock ProductCatalogClient with Mockito?
- A Mockito mock replaces the **whole HTTP layer**, so it proves only that your code calls a Java method.
  - It can't catch a wrong URL, a missing `Authorization` header, a JSON field that doesn't match, or a timeout that isn't configured.

- In ShopLite, the token relay interceptor and the "invalidate the token after a 401" logic only show their effect **on the wire**.
  - Removing the `containsHeader` check makes the release send the customer's token, and only the WireMock test sees it.

---

### Q: WireMock or MockRestServiceServer: which do you pick?
- Use **`MockRestServiceServer`** for fast, focused tests of one client's request and response mapping, when the client is a Spring `RestClient` or `RestTemplate`.

- Use **WireMock** when the test needs **real HTTP**: timeouts, retries, circuit breakers, interceptors, a non-Spring client, or a full `@SpringBootTest`.
  - Many teams use both: a client slice per client, and a few WireMock integration tests for the failure paths.

---

### Q: Where do the stubs come from, and how do they stay in sync with the real service?
- Stubs written by hand can **drift**: product-service can rename a field and the WireMock test still passes, because it checks your own assumption.
  - That's the weak spot of both tools.

- **Contract testing** fixes it: the provider publishes contracts, and stubs generated from them are checked against the real provider's tests.
  - Spring Cloud Contract even generates WireMock stubs from the contracts (Test 11).

## Test 10 — @Transactional in tests — rollback and pitfalls

**Answer:**
- When a test method runs inside a Spring **test-managed transaction**, Spring **rolls it back** at the end instead of committing.
  - That happens with `@Transactional` on the test, or automatically in `@DataJpaTest`.
  - Every test then starts from the same data without any cleanup code, which is why it's the default for repository tests.

- The catch is that **nothing is ever committed**.
  - Anything that only happens at commit is never tested: flushing SQL to the database, deferred constraints, `@TransactionalEventListener(AFTER_COMMIT)`, a transaction-aware cache eviction.
  - Hibernate may also return objects from memory instead of reading the database.

- The rollback covers **only the test's own thread and transaction**.
  - Work done by other threads, by a real server in a `RANDOM_PORT` test, or by `REQUIRES_NEW` methods commits for real and is **not** rolled back.
  - So concurrency tests and full HTTP tests must run **without** `@Transactional` and clean up after themselves.

**Key points:**
- **What the rollback gives you:**
  - In ShopLite's `StockReservationServiceTest` (a `@DataJpaTest`), every test reserves product 1 and expects stock 48, because the previous test's reservation was rolled back.
  - With `@Commit` or `@Rollback(false)`, you can keep the data of one test if you really need to.
```java
@DataJpaTest   // each test runs in a transaction that is rolled back
class StockReservationServiceTest { ... }
```

- **Pitfall: false positives from the persistence context.**
  - In one transaction, Hibernate keeps entities in memory, so a test can read back what it just changed without any SQL.
  - Lazy relations still load because the session is open, while in production the same code throws `LazyInitializationException`.
  - Call `flush()` and `clear()` before reading, so the test really goes to the database.
```java
entityManager.flush();   // send the SQL now: constraints are checked
entityManager.clear();   // forget the loaded objects: the next read hits the database
```

- **Pitfall: other threads don't share the test transaction.**
  - A transaction is bound to **one thread**.
  - Code on another thread doesn't see the test's uncommitted rows, and its own work commits for real.
  - In ShopLite, `ConcurrentStockReservationTest` starts 10 threads that reserve the last 8 monitors at the same moment.
  - That only means something with real commits and real row locks, so the class is **not** `@Transactional`.
```java
// NOT @Transactional: every reserve() must really commit, or the other threads would never see it
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ConcurrentStockReservationTest { ... }
```

- **Pitfall: `@Transactional` rolls back your cleanup.**
  - `@BeforeEach` and `@AfterEach` run **inside** the test transaction.
  - If a test that uses other threads is marked `@Transactional`, the threads' reservations stay committed, but the `@AfterEach` release is rolled back.
  - Product 4 then stays at stock 0, and the next test in the same cached context (`ProductApiIntegrationTest`, which expects 8) fails.
```java
@AfterEach
void putTheStockBack() {
    committed.forEach(reservations::release);   // undone if the test class is @Transactional
}
```

- **What the real commits showed:**
  - With the `PESSIMISTIC_WRITE` lock, exactly 8 of 10 orders succeed and 2 get `OutOfStockException`.
  - Without the lock, the `@Version` check makes most of them fail with `ObjectOptimisticLockingFailureException`.
  - For 10 retries with the **same** reservation id, one wins and the others get `DataIntegrityViolationException` on the primary key, so the stock is still taken only once.

**Follow-ups:**

### Q: Does @Transactional on a RANDOM_PORT test roll back the data written by the request?
- No.
  - The request runs on a **Tomcat thread** in its own transaction, which commits before the response is sent.
  - The test's transaction lives on the test thread and has nothing to roll back.

- Only `MockMvc` tests run the controller on the **test thread**, so there the test transaction does cover the request.
  - That's one more difference between the two web testing styles.

---

### Q: How do you clean up in tests that really commit?
- Use **unique data per test**, such as random IDs, and undo what the test did, for example by releasing the reservations it made.
  - Alternatively, run SQL cleanup scripts with `@Sql(executionPhase = AFTER_TEST_METHOD)`, or truncate the tables.

- Avoid **`@DirtiesContext`** just for data: it throws away the cached context and restarts the container, which makes the suite slow.

---

### Q: In the duplicate-retry test, the losers get an error. Is that a bug?
- The **data** is safe: the primary key lets only one insert succeed, and the losing transactions roll back, including their stock change.
  - The test calls the service directly, so it sees that `DataIntegrityViolationException`.

- Over HTTP, the caller never sees it: `ProductController` catches `DataIntegrityViolationException` and runs `reserve` **once more** in a new transaction.
  - That second run finds the winner's committed reservation and returns the normal **replay** answer.

- Another way is to lock the product rows **before** checking for an existing reservation.
  - A concurrent duplicate then waits for the winner's commit and finds its reservation, instead of trying to insert it again.

## Test 11 — Contract testing — Spring Cloud Contract / Pact; backward compatibility

**Answer:**
- A **contract** is the agreed shape of one service's API as another service uses it: request path, method, headers, body, and the response fields the caller relies on.
  - A **contract test** checks both sides against the same contract **separately**.
  - The **consumer** proves it sends that request and can handle that response, and the **provider** proves it really answers that way.
  - No one has to run both services together.

- **Pact** is **consumer-driven**.
  - The consumer's tests run against a Pact mock server and write a **pact file** (JSON) with the interactions they used.
  - The provider's build then replays every interaction against itself and fails if any answer doesn't match.
  - **Spring Cloud Contract** works the other way round: the provider writes the contracts, and the plugin generates provider tests plus **WireMock stubs** for consumers.
  - In 2026, Spring Cloud Contract left the Spring Cloud release train and moved to Stubborn.sh, so Pact is the common choice in new projects.

- Contracts protect **backward compatibility**.
  - A provider may add fields or endpoints, because consumers that match by type ignore what they don't use.
  - Renaming or removing a field, changing a type, or changing a status code **breaks** the contract, and the provider's build fails **before** the change is deployed.

**Key points:**
- **Consumer test (order-service):**
  - Each `@Pact` method describes one interaction with a **provider state** (`given`), the request, and the minimal response the consumer needs.
  - **Matchers** like `integerType` and `stringType` check the type, not the example value.
  - The test then calls the real `ProductCatalog` against the mock server, and Pact writes the file only if the test passes.
```java
@Pact(consumer = "order-service")
V4Pact reserveProductsInStock(PactDslWithProvider builder) {
    return builder
            .given("products 1 and 3 are in stock")
            .uponReceiving("a stock reservation for products 1 and 3")
                .method("POST").path("/api/products/reservations")
                .matchHeader("Authorization", "Bearer .+", "Bearer customer-token")
            .willRespondWith()
                .status(200)
                .body(newJsonArrayMinLike(1, product -> product.object(item -> {
                    item.integerType("productId", 1);
                    item.stringType("name", "Wireless Mouse");
                    item.decimalType("unitPrice", new BigDecimal("24.99"));
                })).build())
            .toPact(V4Pact.class);
}
```

- **Provider test (product-service):**
  - `@Provider` and `@PactFolder` load the pact files for this provider, and one `@TestTemplate` runs once **per interaction**.
  - The target here is the real web layer (`@WebMvcTest` with security and the exception handler), with the services mocked.
  - Pact's `spring7` module brings the Spring 7 MockMvc target.
```java
@Provider("product-service")
@PactFolder("../pacts")
@WebMvcTest(ProductController.class)
class ProductServicePactVerificationTest {
    @BeforeEach
    void replayAgainstMockMvc(PactVerificationContext context) {
        context.setTarget(new Spring7MockMvcTestTarget(mockMvc));
    }

    @TestTemplate
    @ExtendWith(PactVerificationSpring7Provider.class)
    void honoursTheContract(PactVerificationContext context) {
        context.verifyInteraction();
    }
}
```

- **Provider states:**
  - The `given("...")` text links an interaction to a `@State` method on the provider side, which prepares the data or mocks for it.
  - The names must match exactly, so they are part of the contract.
```java
@State("product 4 has only 3 in stock")
void productFourAlmostSoldOut() {
    given(reservations.reserve(any(UUID.class), any())).willThrow(new OutOfStockException(4L, 5, 3));
}
```

- **Sharing the pact file:**
  - In a real setup, the consumer's CI **publishes** pacts to a **Pact Broker**, and the provider's CI fetches them.
  - The broker also answers **can-i-deploy**: is this version compatible with what's in production?
  - In ShopLite, the file is committed in `shoplite-ms/pacts/` instead: order-service's tests rewrite it, and product-service verifies the committed version.

- **What it catches:**
  - If product-service renames `name` to `productName`, verification fails with `Actual map is missing the following keys: name`.
  - If order-service starts to need a `currency` field, its own test still passes, but product-service's verification fails until the provider sends it.
  - That's the **consumer-driven** part.

**Follow-ups:**

### Q: How is a contract test different from the WireMock test?
- A WireMock stub is written by the consumer and **never checked** against the real provider, so it can drift silently.
  - A pact is the same kind of stub, but the provider's build **verifies** it, so both sides are tied to one shared file.

- Contract tests check the **shape** of the API, not the business logic.
  - The provider's own tests still cover that, so contract tests don't replace them.

---

### Q: Why match by type and not by the exact example values?
- The provider's data differs from the consumer's examples: other names, prices or IDs.
  - Exact values would make every data change break the contract.
  - **Type matchers** say "a string must be here", which is what the consumer actually depends on.

- Use exact values only where the consumer really depends on them, such as a status code or an enum value it switches on.

---

### Q: How do you make a breaking change, like renaming a field?
- **Expand, then contract**:
  - First add the new field next to the old one, and let consumers move to it, which updates their pacts.
  - Remove the old field only when no consumer's pact uses it anymore, and the broker's **can-i-deploy** check tells you when that's true.

- For bigger changes, offer a **new API version** (ShopLite's `API-Version` header) and keep the old one running until every consumer has moved.

---

### Q: Consumer-driven (Pact) or provider-driven (Spring Cloud Contract)?
- **Consumer-driven** fits when teams own their consumers: the provider learns exactly which fields are used and can remove the rest safely.
  - It works across languages because the pact file is plain JSON.

- **Provider-driven** fits a public API with many unknown consumers.
  - The provider publishes its contracts and stubs, and consumers test against those stubs.
