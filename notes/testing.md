# Spring Testing — Notes

## Test 1 — Testing pyramid — unit vs integration vs E2E

**Answer:**
- The **testing pyramid** says to write **many fast unit tests** at the bottom, **fewer integration tests** in the middle, and **only a few end-to-end tests** at the top. The higher a test sits, the more real parts it runs, so it is **slower, more brittle and harder to debug**, but it proves more about the real system.

- A **unit test** checks one class with its dependencies replaced by mocks, an **integration test** checks that a few real parts work together (Spring context, database, HTTP), and an **end-to-end (E2E) test** sends a request through the whole running system like a real user would.

- The other names you hear, like **smoke, regression, contract or load tests**, are not extra layers. They describe **why** a test is run or **what** it checks, and they are built from the same unit, integration or E2E techniques.

**Key points:**
- **Unit test:** one class, no Spring context, no database, runs in **milliseconds**. In ShopLite, `OrderPlacementSaga` is tested with mocked `ProductCatalog`, `OrderService` and `PaymentGateway`, and the test checks that a declined payment cancels the order.
```java
when(paymentGateway.charge(any(), any())).thenThrow(new PaymentDeclinedException("declined"));
assertThatThrownBy(() -> saga.placeOrder(request)).isInstanceOf(PaymentDeclinedException.class);
verify(orderService).markCancelled(orderId);
```

- **Integration test:** real parts working together, usually with a **Spring test slice** or a full context. Examples are a `@DataJpaTest` against a real **Postgres in Testcontainers**, or a `@WebMvcTest` that runs the real controller, JSON mapping and validation. Some teams call the narrow ones (one slice) **component tests**.

- **End-to-end test:** the **whole system** is started (gateway, services, databases), and the test calls it from outside. In ShopLite, that's placing an order through `http://localhost:8080` and checking that the stock went down in product-service. They catch wiring problems no other test sees, but they are **slow and flaky**, so keep only a few for the **most important user journeys**.

- **Tests named by purpose:**
  - A **smoke test** is a tiny, quick check right after a deployment that the app is alive and the main path works, like `GET /actuator/health` and one product read.
  - A **regression test** is any test that is run again after a change, so a bug that was fixed doesn't come back.
  - An **acceptance test** checks a business requirement, often written with the product owner, for example "a declined payment releases the stock".

- **Tests named by what they check:**
  - A **contract test** checks that a provider and its consumer agree on the API, for example that product-service's `POST /reservations` still returns what order-service expects (Test 11).
  - **Performance and load tests** measure speed and behaviour under many users, and **security tests** look for holes like missing authorization.

- **Why the pyramid shape:** a failing unit test points straight at the broken class, and thousands of them run in seconds on every build. A failing E2E test only says "something in the chain broke". The opposite shape, mostly E2E tests, is called the **ice-cream cone** anti-pattern: slow builds and tests nobody trusts.

**Follow-ups:**

### Q: How many types of tests are there?
- There is no fixed number, because the names come from **two different questions**. The **scope** question (how much of the system runs) gives unit, integration and end-to-end. The **purpose** question (why it runs) gives smoke, regression, acceptance, contract, performance and security tests.

- So one test can have **two names**: a test that places one order through the gateway after a deploy is both an **E2E test** (scope) and a **smoke test** (purpose).

---

### Q: What is the difference between a unit test and an integration test in Spring?
- A **unit test** creates the class with `new` (or Mockito's `@InjectMocks`) and **never starts a Spring context**. An **integration test** lets Spring build the beans, with `@SpringBootTest` for the whole app or a **slice** like `@WebMvcTest` or `@DataJpaTest` for one layer.

- The rule of thumb: if the test needs Spring's behaviour (transactions, JSON mapping, security filters, SQL), it is an integration test. If it only checks your own logic, keep it a unit test.

---

### Q: What is the testing trophy, and is the pyramid still right for microservices?
- The **testing trophy** (from Kent C. Dodds) puts **integration tests** in the largest part instead of unit tests, because they give the most confidence per test. For microservices, many teams agree: most bugs sit in the **wiring** (HTTP, JSON, database, security), and a small service has little logic to unit-test.

- Both shapes agree on the top: **few E2E tests**. Between services, **contract tests** replace most E2E tests, because they check each service's API on its own build, without starting the whole system.

## Test 2 — JUnit 5 — lifecycle, @ParameterizedTest, @Nested, assertions

**Answer:**
- **JUnit 5** (JUnit Jupiter) is the standard Java test framework, and Spring Boot's test starter brings it along with **AssertJ** and **Mockito**. A test is a method annotated with `@Test`, and JUnit creates a **new instance of the test class for every test method**, so tests don't share state by accident.

- The **lifecycle annotations** run setup and cleanup code: `@BeforeEach` / `@AfterEach` run around **every** test, and `@BeforeAll` / `@AfterAll` run **once per class** and must be `static`. `@ParameterizedTest` runs one test method with **many inputs**, and `@Nested` groups related tests in inner classes.

- **Assertions** check the result: JUnit has `assertEquals`, `assertThrows` and `assertAll`, but most Spring projects use **AssertJ** (`assertThat(...)`), because it reads like a sentence and gives clearer failure messages.

**Key points:**
- **Lifecycle order:** JUnit runs `@BeforeAll` **once** before the first test and `@AfterAll` **once** after the last one. In between, every single test goes through the same four steps.
```
@BeforeAll                 once, before all tests (static)

  test 1:  new test-class instance → @BeforeEach → @Test → @AfterEach
  test 2:  new test-class instance → @BeforeEach → @Test → @AfterEach
  test 3:  ...

@AfterAll                  once, after all tests (static)
```

- **Which one to use:** put **cheap objects** in `@BeforeEach`, so every test starts with a fresh, clean copy. Use `@BeforeAll` only for **expensive setup that tests only read**, because one test changing it would affect all the others.
```java
@BeforeEach
void createGateway() {
    gateway = new FakePaymentGateway(new BigDecimal("300.00"));   // fresh for every test
}
```

- **@ParameterizedTest** replaces copy-pasted tests that differ only in the input. The values come from a **source**: `@ValueSource` for one simple value, `@CsvSource` for several columns, `@MethodSource` for objects built in code, and `@EnumSource` for enum constants. Each input shows up as its **own test** in the report, so you see exactly which value failed.
```java
@ParameterizedTest(name = "{0} is declined")
@CsvSource({"300.01, ORD-2", "498.00, ORD-3"})
void declinesAmountsAboveTheLimit(BigDecimal amount, String reference) { ... }
```

- **@Nested** inner classes group tests by situation, like "retries" and "does not retry" for ShopLite's retry rule. The inner class is **non-static**, so it can use the outer class's fields, and the outer `@BeforeEach` runs before the inner one. Together with **`@DisplayName`**, the test report reads like a specification.

- **Testing exceptions:** JUnit's `assertThrows` **returns the exception**, so you can check its fields next. AssertJ's `assertThatThrownBy` does the same check in one fluent chain.
```java
assertThatThrownBy(() -> gateway.charge("ORD-2", new BigDecimal("300.01")))
        .isInstanceOf(PaymentDeclinedException.class)
        .hasMessageContaining("exceeds sandbox limit");
```

- **assertAll** runs **every** check in the group and reports all failures together, instead of stopping at the first one. That's useful when one result has several fields to verify.

- **Boundary values** are the most valuable inputs: for a limit of 300.00, test 299.99, **300.00 exactly** and 300.01. A `>` written as `>=` is a classic bug that only the exact boundary catches.

**Follow-ups:**

### Q: What changed from JUnit 4 to JUnit 5?
- The annotations were renamed: `@Before` became **`@BeforeEach`**, `@BeforeClass` became **`@BeforeAll`**, `@Ignore` became **`@Disabled`**, and `@RunWith` became **`@ExtendWith`**. Test classes and methods no longer need to be `public`.

- JUnit 5 added **parameterized tests**, **nested tests**, **display names** and `assertThrows` as built-in features. **Spring Boot 4** uses **JUnit 6** (the next version of the Jupiter API), which keeps the same annotations, so JUnit 5 tests run unchanged.

---

### Q: Why is the test instance recreated for every test method?
- It keeps tests **independent**: a field changed by one test can't affect the next one, so tests can run in **any order** and still pass. That's the default, `@TestInstance(Lifecycle.PER_METHOD)`.

- With **`@TestInstance(Lifecycle.PER_CLASS)`**, JUnit uses one instance for the whole class, so `@BeforeAll` methods can be non-static. Use it rarely, because shared state between tests is the most common cause of tests that fail only sometimes.

---

### Q: JUnit assertions or AssertJ?
- Both work, but **AssertJ** is the common choice in Spring projects: `assertThat(receipt).startsWith("FAKE")` reads left to right, the IDE suggests the right checks after the dot, and failure messages show the actual value.

- JUnit's own assertions are still useful for **`assertAll`** and **`assertThrows`**. Don't mix both styles within one check, but using both in one project is normal.

## Test 3 — Mockito — @Mock vs @Spy vs @InjectMocks, verify, captors, void methods

**Answer:**
- **Mockito** replaces a class's dependencies with **test doubles**, so a unit test checks only that one class. In ShopLite, `OrderPlacementSaga` is tested without product-service, a database or a payment provider: its `ProductCatalog`, `OrderService` and `PaymentAttemptService` are mocks.

- A **`@Mock`** is a fake object whose methods do nothing and return empty values (`null`, `0`, empty lists) until you **stub** them with `when(...).thenReturn(...)`. A **`@Spy`** wraps a **real object**: its real methods run, but you can still verify calls or stub single methods. **`@InjectMocks`** creates the class under test and passes the mocks and spies into its constructor.

- After the call, **`verify`** checks that a dependency was called, how often and with which arguments. An **`ArgumentCaptor`** records the argument so you can inspect it, and **void methods** are stubbed with `doThrow(...).when(mock).method()`, because `when(...)` needs a return value.

**Key points:**
- **The setup:** `@ExtendWith(MockitoExtension.class)` makes Mockito create the annotated fields before every test. No Spring context is started, so the test runs in milliseconds.
```java
@ExtendWith(MockitoExtension.class)
class OrderPlacementSagaTest {
    @Mock ProductCatalog productCatalog;
    @Mock OrderService orderService;
    @Spy PaymentGateway paymentGateway = new FakePaymentGateway(new BigDecimal("300.00"));
    @InjectMocks OrderPlacementSaga saga;
}
```

- **Stubbing** says what a mock returns for this test: `when(orderService.createPlacedOrder(any(), any(), any())).thenReturn(order)`. **Argument matchers** like `any()`, `eq(...)` and `startsWith(...)` match arguments loosely. If one argument uses a matcher, **all of them must**, so a fixed value is wrapped in `eq(...)`.

- **Mock vs spy in ShopLite:** the catalog and order service are **mocks**, because the test decides what they answer. The payment gateway is a **spy on the real `FakePaymentGateway`**, so the real rule "decline above 300.00" decides the outcome, and the test can still `verify(paymentGateway).charge("ORD-42", ...)`.

- **verify** checks behaviour that has no return value, which is the main point for an orchestrator like the saga. `never()`, `times(2)` and `verifyNoInteractions(...)` check what must **not** happen, and `inOrder(...)` checks the **order** of the steps.
```java
verify(orderService).markCancelled(42L);              // void method: verify is the only way to check it
verify(productCatalog, never()).release(any());       // the outbox does the release, not the saga
verifyNoInteractions(paymentGateway);                 // a failed step 2 never charges
```

- **ArgumentCaptor** grabs a value the class created **inside** the method, which the test can't know in advance. The saga makes a random `reservationId`, and the captor proves that the **same** ID went to `reserve` and then to `release`.
```java
verify(productCatalog).reserve(reservationId.capture(), any());
verify(productCatalog).release(reservationId.getValue());
```

- **Void methods:** `when(mock.release(id))` doesn't compile, because `release` returns nothing. The `do...` family puts the action first: `doThrow(...)`, `doNothing()`, `doAnswer(...)`.
```java
doThrow(new ProductCatalogUnavailableException(cause)).when(productCatalog).release(any());
```

**Follow-ups:**

### Q: When do you use a spy instead of a mock?
- Use a **spy** when you want the **real behaviour** of an object but still need to verify a call or replace **one** method. In ShopLite, the spy on `FakePaymentGateway` keeps the real decline rule.

- Spies should be rare. If a test has to stub half of a real object, that object is doing too much. With spies, use `doReturn(x).when(spy).method()`, because `when(spy.method())` **calls the real method** while stubbing it.

---

### Q: What is strict stubbing, and what is UnnecessaryStubbingException?
- With `MockitoExtension`, Mockito runs in **strict stubs** mode: a stub that the test **never uses** fails the test with `UnnecessaryStubbingException`. This keeps tests honest, because a leftover stub often means the code no longer takes the path the test thinks it does.

- The fix is to remove the unused stub, not to switch strictness off. Use `lenient().when(...)` only for a stub shared by many tests that some of them really don't need.

---

### Q: How does @InjectMocks choose where to inject?
- It tries **constructor injection** first, using the biggest constructor and matching the mocks **by type**. If that isn't possible, it falls back to setters and then fields.

- It **fails silently**: if a dependency has no matching mock, it simply gets `null`, and the test later crashes with a `NullPointerException`. With **constructor injection** in production code, you can also skip `@InjectMocks` and call `new OrderPlacementSaga(catalog, orderService, gateway, attempts)` yourself, which makes a missing mock a compile error.

---

### Q: Should you mock everything, including entities and value objects?
- No. Mock the **collaborators that do I/O or have their own logic** (repositories, HTTP clients, other services), and use **real objects** for simple data like records and DTOs. ShopLite's test builds a real `PlaceOrderRequest` and real `ReservedProduct` records.

- Mocking a JPA **entity** is acceptable when it can't be built easily, like `Order`, whose ID is generated by the database. But **don't mock the class under test**, and avoid mocking types you don't own, like `RestClient`, because those tests pass while the real library behaves differently.
