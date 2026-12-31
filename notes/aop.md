# Spring AOP — Notes

## AOP 1 — What is AOP, what problems it solves, and terminology (aspect, advice, join point, pointcut, target, weaving)

**Answer:**
- **AOP (Aspect-Oriented Programming)** lets you write logic that applies to many classes **in one place** and attach it to methods **without changing their code**.
  - That kind of logic is called a **cross-cutting concern**, because it cuts across every layer: logging, transactions, security checks, metrics, caching and retries.

- Without AOP, every service method repeats the same boilerplate.
  - Think of starting a timer, opening a transaction and checking a role before the real business logic even begins.
  - That causes **code tangling**, where one method mixes several concerns, and **code scattering**, where the same concern is copy-pasted into dozens of classes.

- In Spring, AOP is implemented with **runtime proxies**.
  - Spring wraps the bean in a proxy, the proxy runs the extra logic around the method call, and then it delegates to the real object.
  - That's exactly how `@Transactional`, `@Cacheable`, `@Async` and `@PreAuthorize` work.

**Key points:**
- **Cross-cutting concern, in ShopLite terms**:
  - `OrderService.placeOrder`, `ProductService.createProduct` and `InventoryService.reserve` all need **timing**, **logging** and a **transaction**.
  - Without AOP, each method has its own try/finally timing code.
  - With AOP, you write that code once in an aspect, and the methods only contain business logic.
```java
// without AOP — repeated in every method
long start = System.nanoTime();
try { /* business logic */ }
finally { log.info("placeOrder took {} ms", (System.nanoTime() - start) / 1_000_000); }
```

- **Aspect and advice**:
  - An **aspect** is the class that holds the cross-cutting logic.
  - In Spring it's a bean annotated with `@Aspect` and `@Component`.
  - An **advice** is one method inside the aspect, and it's the actual code that runs.
  - Its annotation (`@Before`, `@AfterReturning`, `@Around` …) says **when** it runs relative to the target method.
```java
@Aspect
@Component
public class OrderAuditAspect {                       // aspect
    @AfterReturning("execution(* com.shoplite.order.OrderService.placeOrder(..))")
    public void audit() { log.info("order placed"); } // advice
}
```

- **Join point and pointcut**:
  - A **join point** is a point in the program where an advice *could* run.
  - In Spring AOP that's always a **method execution** on a Spring bean.
  - A **pointcut** is an expression that **selects which join points** an advice applies to.
  - Examples are `execution(...)`, which matches by method signature, and `@annotation(...)`, which matches methods carrying a given annotation.
```java
@Pointcut("execution(* com.shoplite..*Service.*(..))")  // every method of every *Service in com.shoplite
public void serviceMethods() {}
```

- **Target and proxy**:
  - The **target** is the original bean whose method is being advised, for example the real `OrderService` object.
  - The **proxy** is the wrapper Spring creates around it, and that proxy is what gets injected into `OrderController`.
  - So when the controller calls `orderService.placeOrder()`, it actually calls the proxy, which runs the advice and then calls the target.

- **Weaving**:
  - **Weaving** means linking aspects to targets so that the advice actually runs.
  - Spring AOP weaves at **runtime**, by creating proxies when the beans are created at startup.
  - **AspectJ** can also weave at **compile time** or **load time** by changing the bytecode, which is more powerful but needs an extra compiler or agent (AOP 8).

- **One-sentence summary to remember**: the **aspect** is the class, an **advice** is *what* runs and *when*, a **pointcut** is *where* it runs, a **join point** is one matched method call, the **target** is the real bean, and **weaving** is how Spring connects them (with proxies at runtime).

**Follow-ups:**

### Q: Give real examples of AOP you already use in Spring without writing an aspect.
- **`@Transactional`** opens a transaction before the method and commits or rolls back after it, all done by a proxy.
  - **`@Cacheable`** checks the cache before calling the method and skips the call on a hit.

- **`@Async`** submits the method to a thread pool instead of running it on the caller's thread, and **`@PreAuthorize`** checks the user's roles before the method runs.
  - All of these work only through calls that go **through the proxy** (AOP 4 and AOP 5).

---

### Q: When should you NOT use AOP?
- Don't use it for **business logic**, like calculating an order total or deciding a discount, because that logic becomes invisible when you read the service class.
  - AOP is for **technical concerns** that are the same everywhere.

- Also avoid overly broad pointcuts such as `execution(* *(..))`.
  - They match far more methods than you intended, they make debugging hard and they add proxy overhead to beans that don't need it.

---

### Q: What's the difference between a join point and a pointcut?
- A **join point** is a single concrete place where advice can run.
  - In Spring that's one specific method execution, for example the call to `OrderService.placeOrder(request)`.

- A **pointcut** is the **rule** that matches a set of join points, for example "every public method in a class ending with `Service`".
  - So a pointcut is like a query, and join points are the rows it returns.

## AOP 2 — Advice types and when to use each; why @Around is most powerful, forgetting proceed(), JoinPoint vs ProceedingJoinPoint

**Answer:**
- Spring AOP has **five advice types**, and each one says **when** the aspect code runs relative to the target method.
  - **`@Before`** runs before it, **`@AfterReturning`** runs only when it returns normally, **`@AfterThrowing`** runs only when it throws, **`@After`** always runs like a `finally` block, and **`@Around`** wraps the whole call.

- I pick the **weakest advice that does the job**, because it's simpler and harder to get wrong.
  - For example, an audit log of placed orders is `@AfterReturning`, alerting on failures is `@AfterThrowing`, and timing or retrying a method needs `@Around`.

- **`@Around`** is the most powerful because it decides **whether, when and how** the target runs.
  - It gets a **`ProceedingJoinPoint`** and must call **`proceed()`** to run the method.
  - If you forget to call it, the real method never runs and the caller gets `null`.

**Key points:**
- **`@Before`**:
  - It runs before the method and gets a **`JoinPoint`**, which gives you the method signature and the arguments.
  - It can't stop the call, except by throwing an exception, and that's how a validation or permission check would block it.
  - In ShopLite I use it to log every order attempt.
```java
@Before("execution(* com.shoplite.order.OrderService.placeOrder(..)) && args(request)")
public void beforePlaceOrder(JoinPoint jp, PlaceOrderRequest request) {
    log.info("{} called for {}", jp.getSignature().getName(), request.customerEmail());
}
```

- **`@AfterReturning`** and **`@AfterThrowing`**:
  - `returning = "order"` hands the method's **return value** to the advice parameter named `order`, and `throwing = "ex"` hands over the **exception**.
  - The parameter type also works as a **filter**: with `ProductNotFoundException ex`, the advice runs only for that exception.
  - `@AfterThrowing` **doesn't swallow** the exception, so the caller and the `@RestControllerAdvice` still get it.
```java
@AfterReturning(pointcut = "...placeOrder(..))", returning = "order")
public void placed(OrderResponse order) { log.info("Order {} placed, total {}", order.id(), order.total()); }

@AfterThrowing(pointcut = "...placeOrder(..))", throwing = "ex")
public void failed(Exception ex) { log.warn("placeOrder failed: {}", ex.getMessage()); }
```

- **`@After`**:
  - It runs **whether the method returned or threw**, just like `finally`, so it's for cleanup such as clearing an MDC key.
  - It can't see the return value or the exception.
  - Since **Spring 5.2.7**, inside one aspect, `@After` runs **after** `@AfterReturning` and `@AfterThrowing`.

- **`@Around` and `proceed()`**:
  - The advice gets a **`ProceedingJoinPoint`**.
  - Calling **`proceed()`** runs the real method, and the advice must **return what it returned**.
  - Because the advice controls the call, it can time it, retry it, cache it, or change the arguments and the result.

- **Two common `@Around` bugs**:
  - **Forgetting `proceed()`**, so the real method never runs, and **forgetting to return the result**, so the caller gets `null`.
  - Also, `proceed()` can throw anything, so the advice must **declare `throws Throwable`** or catch it.
```java
@Around("execution(* com.shoplite.order.OrderService.placeOrder(..))")
public Object time(ProceedingJoinPoint pjp) throws Throwable {
    long start = System.nanoTime();
    try {
        return pjp.proceed();              // run placeOrder and pass its result back
    } finally {
        log.info("{} took {} ms", pjp.getSignature().toShortString(), (System.nanoTime() - start) / 1_000_000);
    }
}
```

- **`JoinPoint` vs `ProceedingJoinPoint`**:
  - **`JoinPoint`** is read-only information about the intercepted call, with `getSignature()`, `getArgs()` and `getTarget()`, and it can be the first parameter of any advice.
  - **`ProceedingJoinPoint`** extends it and adds **`proceed()`**, so it's **only allowed in `@Around`**, because only `@Around` is responsible for running the method.

- **Execution order in one aspect**, for a successful call: `@Around` (code before `proceed()`) → `@Before` → **target method** → `@AfterReturning` → `@After` → `@Around` (code after `proceed()`).
  - For a failing call, `@AfterThrowing` replaces `@AfterReturning`.

**Follow-ups:**

### Q: Why not use @Around for everything, since it can do it all?
- `@Around` is easy to break: forgetting `proceed()`, swallowing the exception in a `catch`, or returning the wrong value all change the method's behavior.
  - With `@AfterReturning`, the framework handles the call and the result for you, so those bugs can't happen.

- A narrow advice type also **documents your intent**.
  - Someone reading `@AfterThrowing` knows immediately that it only reacts to failures and can't change the result.

---

### Q: Can @AfterThrowing stop the exception or turn it into a different response?
- No.
  - `@AfterThrowing` only **observes** the exception, and after it finishes, the same exception keeps propagating to the caller.
  - It can throw a *different* exception, which replaces the original one, but it can't make the method return normally.

- To actually **recover**, for example by returning a fallback value, you need `@Around` with a `try/catch` around `proceed()`.
  - For HTTP responses, a `@RestControllerAdvice` is the right place, not an aspect.

---

### Q: Can @Around call proceed() more than once?
- Yes.
  - Each `proceed()` call runs the target method again, and that's how retry logic works: catch the exception and call `proceed()` again, up to a limit.
  - Spring's **`@Retryable`** is built on exactly this idea.

- Be careful with **non-idempotent** methods such as `placeOrder`.
  - Retrying a call that already charged the card would charge it twice.

## AOP 3 — How Spring AOP works internally — JDK proxy vs CGLIB

**Answer:**
- At startup, Spring checks each bean: does any aspect apply to it?
  - That includes the built-in ones behind `@Transactional` and `@Async`.
  - If yes, Spring **wraps the bean in a proxy** and stores the **proxy** in the context instead of the original object.
  - Every bean that injects it gets the proxy, so each call runs the advice first and then reaches the real object.

- Spring can build that proxy in two ways.
  - A **JDK dynamic proxy** is a generated class that **implements the bean's interfaces**, and **CGLIB** generates a **subclass** of the bean's class that overrides its methods.

- **Spring Boot uses CGLIB by default** (`spring.aop.proxy-target-class=true`), even when the bean has an interface.
  - Plain Spring Framework uses a JDK proxy when there's an interface and falls back to CGLIB only when there isn't one.

**Key points:**
- **Where proxies get created**:
  - Spring uses a special **`BeanPostProcessor`**, a hook that can modify or replace each bean right after it's initialized.
  - After `OrderService` is created and its dependencies are injected, this post-processor sees that `OrderService` has `@Transactional` methods and matches `OrderAuditAspect`'s pointcut, so it returns a proxy instead.
  - That's why `OrderController` receives `OrderService$$SpringCGLIB$$0` and not `OrderService` itself.

- **JDK dynamic proxy**:
  - It's built into the JDK (`java.lang.reflect.Proxy`) and creates a class like `jdk.proxy2.$Proxy87` that **implements the interface only**.
  - It's **not** a subclass of the bean's class, so it can only be injected **by the interface type**.
  - If `FakePaymentGateway` were JDK-proxied, injecting `PaymentGateway` would work, but injecting `FakePaymentGateway` would fail.
```java
PaymentGateway gateway = ctx.getBean(PaymentGateway.class);          // OK — proxy implements the interface
FakePaymentGateway fake = ctx.getBean("fakePaymentGateway", FakePaymentGateway.class);
// BeanNotOfRequiredTypeException: ... but was actually of type 'jdk.proxy2.$Proxy87'
```

- **CGLIB proxy**:
  - Spring generates a **subclass at runtime** (`OrderService$$SpringCGLIB$$0`) that overrides each method to run the advice and then call the real bean.
  - CGLIB is repackaged inside `spring-core`, so it needs no extra dependency.
  - Because the proxy **is an `OrderService`**, it can be injected by the class type or by the interface type.

- **CGLIB limits come from subclassing**:
  - It **can't proxy a `final` class**, because a final class can't be subclassed, so the app fails at startup.
  - It **can't override `final`, `private` or `static` methods** either, so those methods run **without any advice**, silently.
  - This is why `@Transactional` on a `private` method does nothing (AOP 4).

- **Why Boot defaults to CGLIB**:
  - With JDK proxies, injecting a bean by its **concrete class** fails at runtime, and that confused many developers.
  - CGLIB works for both styles of injection, so Boot 2.0 made it the default.
  - You can switch back with `spring.aop.proxy-target-class=false`, but there's rarely a reason to.
```yaml
spring:
  aop:
    proxy-target-class: false   # JDK proxies for beans with interfaces; CGLIB only when there is no interface
```

- **Checking at runtime**:
  - **`AopUtils`** tells you whether a bean is a proxy and which kind it is, and `AopUtils.getTargetClass` returns the real class behind it.
  - In the debugger you can also simply look at the injected field's class name.
```java
AopUtils.isAopProxy(bean);        // true for both kinds
AopUtils.isCglibProxy(bean);      // OrderService$$SpringCGLIB$$0
AopUtils.isJdkDynamicProxy(bean); // jdk.proxy2.$Proxy87
```

**Follow-ups:**

### Q: Why does OrderService stay a CGLIB proxy even with proxy-target-class=false?
- `OrderService` doesn't implement any interface, and a JDK proxy can only implement interfaces.
  - So Spring has no choice and **falls back to CGLIB** for it.

- The `proxy-target-class=false` setting only changes beans that **do** have interfaces, such as `FakePaymentGateway implements PaymentGateway`.

---

### Q: Is the bean's constructor called twice with CGLIB?
- Not anymore.
  - Old CGLIB proxies called the constructor once for the real bean and again for the proxy subclass.
  - Since **Spring 4**, Spring creates the proxy instance with **Objenesis**, a library that creates objects **without calling the constructor**.

- So constructor injection and the logic inside constructors run only once, for the real bean.
  - The proxy's own fields stay empty, because it **delegates** every call to the real bean.

---

### Q: Does a proxy affect performance?
- Each call through a proxy adds a small overhead for the advice chain, but it's **microseconds**.
  - That's negligible compared to a database query or an HTTP call, which is what services usually do.

- The real cost is in **behavior** rather than speed.
  - Calls that skip the proxy, like self-invocation or `private` methods, silently lose `@Transactional`, `@Async` and your aspects.

## AOP 4 — Self-invocation problem and final/private/static limits — why they bypass @Transactional/@Async, and fixes

**Answer:**
- Spring AOP only works on calls that **go through the proxy**.
  - When a method calls another method of the **same class** with `this.method()`, the call goes straight to the **target object**, not to the proxy.
  - So no advice runs, and that means no `@Transactional`, no `@Async`, no `@Cacheable` and none of my own aspects.
  - This is called the **self-invocation problem**.

- **`final`, `private` and `static` methods** have the same result for a different reason.
  - A CGLIB proxy is a **subclass**, and a subclass **can't override** these methods, so a call to them always runs the original code with no advice.
  - Spring doesn't report an error, so the annotation is **silently ignored**.

- The cleanest fix is to **move the method into a separate bean** and inject that bean, so the call goes through its proxy.
  - Other options are **self-injection** with `@Lazy`, **`AopContext.currentProxy()`**, **programmatic** code like `TransactionTemplate`, or switching to **AspectJ weaving**, which doesn't use proxies at all.

**Key points:**
- **Why `this` skips the proxy**:
  - The proxy only sits **in front of** the bean, between the caller and the target.
  - `OrderController` holds the proxy, so its call to `orderService.placeOrder()` passes through the advice chain.
  - But inside `OrderService`, `this` points to the **real object**, not the proxy, so an internal call never goes back out through it.
```java
@Service
@Transactional(readOnly = true)                 // class-level default for every public method
public class OrderService {

    public List<OrderResponse> placeAll(List<PlaceOrderRequest> requests) throws PaymentDeclinedException {
        List<OrderResponse> placed = new ArrayList<>();
        for (PlaceOrderRequest request : requests) {
            placed.add(placeOrder(request));    // ❌ same as this.placeOrder(...) — proxy skipped
        }
        return placed;
    }

    @Transactional(rollbackFor = PaymentDeclinedException.class)
    public OrderResponse placeOrder(PlaceOrderRequest request) throws PaymentDeclinedException { ... }
}
```

- **What actually happens in that example**, step by step:
  - The controller calls `placeAll` **through the proxy**, so `placeAll` starts the **class-level read-only transaction**.
  - Inside it, `placeOrder(request)` skips the proxy, so `placeOrder`'s own `@Transactional(rollbackFor = ...)` is **ignored**.
  - Its INSERTs run in the read-only transaction, and PostgreSQL rejects them with `cannot execute INSERT in a read-only transaction`.
  - Without the class-level annotation there'd be **no transaction at all**. Either way, `placeOrder`'s settings and `OrderAuditAspect` never apply.

- **Unqualified calls are self-calls too**:
  - Writing `placeOrder(request)` without `this.` is exactly the same as `this.placeOrder(request)`, because the compiler adds the `this`.
  - The same goes for method references and lambdas like `this::placeOrder` or `r -> placeOrder(r)`.
  - The only thing that matters is whether you call through **`this`** (the target) or through an **injected reference** (the proxy).

- **It affects every proxy-based feature, not only transactions**:
  - If `placeAll` called `placeOrder` internally, `OrderAuditAspect` wouldn't log `AUDIT ... attempt`, and `placeOrder`'s own `@Transactional(rollbackFor = PaymentDeclinedException.class)` wouldn't apply.
  - A self-invoked **`@Async`** method runs **synchronously on the caller's thread**, and a self-invoked **`@Cacheable`** method **always runs** and never reads the cache.

- **`final` / `private` / `static` limits**:
  - CGLIB generates `OrderService$$SpringCGLIB$$0` as a subclass, and Java doesn't allow a subclass to override `private`, `final` or `static` methods.
  - A **`final` class** goes further: Spring can't create the subclass at all, so startup **fails** whenever the class needs a proxy.
  - JDK proxies have a similar limit, because they only intercept **interface methods**.
```java
@Transactional private void markPaid(Order o) { ... }   // ❌ private — never intercepted
@Transactional public final void cancel(Long id) { ... } // ❌ final — proxy can't override it
```

- **Fix 1 — move the method to a separate bean (preferred)**:
  - Put the batch logic in a different class that injects `OrderService`.
  - Then every call goes through `OrderService`'s proxy.
  - This is also the **cleanest design**, because each class has one job.
  - ShopLite already does this: `OrderService` calls `PaymentAttemptService.recordDeclined(...)`, which is a separate bean, so its `REQUIRES_NEW` transaction actually works.
```java
@Service
public class BulkOrderService {
    private final OrderService orderService;               // the proxy
    public List<OrderResponse> placeAll(List<PlaceOrderRequest> requests) throws PaymentDeclinedException {
        List<OrderResponse> placed = new ArrayList<>();
        for (PlaceOrderRequest request : requests) {
            placed.add(orderService.placeOrder(request));  // ✅ through the proxy — own tx per order
        }
        return placed;
    }
}
```

- **Fix 2 — call the proxy from inside the class**:
  - You can inject the bean into itself with **`@Lazy`**, so Spring injects a lazy proxy and the circular dependency doesn't fail.
  - Or you can enable **`@EnableAspectJAutoProxy(exposeProxy = true)`** and call **`((OrderService) AopContext.currentProxy()).placeOrder(r)`**.
  - Both work, but they make the code depend on Spring's internals, so I use them only when splitting the class really doesn't make sense.

- **Fix 3 — avoid the proxy**:
  - For transactions, **`TransactionTemplate`** lets you start a transaction in code exactly where you need it, so no proxy is involved.
  - **AspectJ compile-time or load-time weaving** changes the bytecode of the class itself, so even self-calls and `private` methods are advised.
  - It's rarely used, because it needs an extra compiler or JVM agent (AOP 8).

**Follow-ups:**

### Q: How do you notice this bug in a real project?
- The method **works but behaves wrongly**: data isn't rolled back after an exception, an `@Async` method blocks the request thread, or the cache never gets hit.
  - There's no error message, because Spring simply never intercepted the call.

- To check it, enable `logging.level.org.springframework.orm.jpa.JpaTransactionManager=DEBUG` and look for `Creating new transaction` when the method is called.
  - You can also put a breakpoint inside the method and look at the stack trace: if there's no `CglibAopProxy` or `TransactionInterceptor` frame, the proxy was skipped.

---

### Q: Does @Transactional work on a protected or package-private method?
- Since **Spring 6**, yes, with CGLIB proxies (Boot's default), because a subclass can override `protected` and package-private methods.
  - Before Spring 6, `@Transactional` was only applied to `public` methods.

- **`private`** methods are still never intercepted, because no subclass can override them.
  - In practice I keep transactional methods `public`, so it's obvious that they're part of the bean's API.

---

### Q: Why is splitting into a separate bean better than self-injection?
- Self-injection and `AopContext.currentProxy()` work, but they hide a **circular dependency** and tie the business code to Spring's proxy mechanism.
  - A new developer could also easily remove the "strange" self-reference without understanding why it's there.

- Splitting the class removes the problem for good and usually improves the design.
  - Something like "place many orders" is a **different responsibility** from "place one order" anyway.

## AOP 5 — Spring features built on AOP (@Transactional, @Cacheable, @Async, @PreAuthorize, @Retryable)

**Answer:**
- Many of Spring's most-used annotations are **ready-made aspects**.
  - You put an annotation on a method, Spring wraps the bean in a **proxy**, and an **interceptor** inside that proxy runs the extra logic around the call.
  - The interceptor is simply a built-in `@Around` advice.

- The main ones are **`@Transactional`** (begin and commit or roll back a transaction), **`@Cacheable`** (return a cached result instead of calling the method), **`@Async`** (run the method on another thread), **`@PreAuthorize`** (check permissions before the call) and **`@Retryable`** (call the method again when it fails).

- Because all of them are proxy-based, they share the **same limits** as my own aspects: they don't work on **self-invocation** or on **`private`/`final`** methods (AOP 4).
  - Most of them also need an **`@Enable...`** annotation to switch on.

**Key points:**
- **`@Transactional`** → **`TransactionInterceptor`**:
  - It begins a transaction before the method and commits after it, or rolls back on a `RuntimeException`.
  - Spring Boot **enables it automatically** when a `DataSource` or JPA is on the classpath, so you don't need `@EnableTransactionManagement`.
  - In ShopLite, `OrderService.placeOrder` runs in one transaction this way (JPA 26).

- **`@Cacheable`** → **`CacheInterceptor`**:
  - Before the call, it builds a **key** from the arguments and looks it up in the cache.
  - On a **hit** the method doesn't run at all, and on a **miss** it runs and the result is stored.
  - It needs **`@EnableCaching`**, and the related annotations are `@CachePut` (always run and update the cache) and `@CacheEvict` (remove an entry).
```java
@Cacheable(cacheNames = "products", key = "#id")
public Product getProduct(Long id) { ... }        // 2nd call with the same id → no SQL
```

- **`@Async`** → **`AsyncExecutionInterceptor`**:
  - Instead of running the method, the proxy **submits it to a thread pool** and immediately returns to the caller, with `void` or a `CompletableFuture`.
  - It needs **`@EnableAsync`**.
  - ShopLite's `OrderNotificationListener` uses `@Async` together with `@TransactionalEventListener`, so the email is sent on a separate thread **after the order commits**.

- **`@PreAuthorize`** → a Spring Security interceptor: before the call, it checks an expression such as `hasRole('ADMIN')` against the current user (the expression language is **SpEL**).
  - If the check fails, it throws **`AccessDeniedException`**.
  - It needs **`@EnableMethodSecurity`**, which **replaced the old `@EnableGlobalMethodSecurity`** in Spring Security 6.
```java
@PreAuthorize("hasRole('ADMIN')")
public void deleteProduct(Long id) { ... }
```

- **`@Retryable`** → a retry interceptor: when the method throws, it calls **`proceed()` again**, up to `maxRetries` times, with a delay between attempts.
  - **What changed**: **Spring Framework 7** has `@Retryable` built in (`org.springframework.resilience.annotation`), switched on with **`@EnableResilientMethods`**.
  - Before that, you needed the separate **Spring Retry** library and `@EnableRetry`, and that library is now in maintenance mode.
```java
@Retryable(includes = ExchangeRateUnavailableException.class, maxRetries = 3, delay = 500)
public ConvertedAmount convert(...) { ... }       // e.g. retry the exchange-rate API call
```

- **Others worth naming**:
  - **`@Validated`** on a class enables **method validation**, so `@Positive int quantity` on a service parameter is checked before the call.
  - **Spring Data repositories** are proxies too.
  - Micrometer's **`@Timed`** and **`@Observed`** use aspects to record metrics and traces.

**Follow-ups:**

### Q: If a method has both @Transactional and @Retryable, which one runs first, and why does it matter?
- The **retry must be the outer** advice, so that every attempt runs in a **fresh transaction**.
  - If the transaction were outside, a failed attempt would leave the transaction **marked rollback-only**, and retrying inside it would fail or work with stale data.

- Spring's built-in interceptors are ordered by their `order` setting, so to be safe you can give the retry advice a higher priority or put the retry on a method in a **different bean** that calls the transactional one.

---

### Q: Why does @Cacheable sometimes "not work"?
- The usual reasons are **self-invocation**, where the method is called from inside the same class so the proxy is skipped, and a **missing `@EnableCaching`**, in which case the annotation is simply ignored.

- Another reason is a **key that changes every time**.
  - For example, a whole request object without `equals`/`hashCode` produces a different key on each call, so you never get a hit.
  - Using a simple `key = "#id"` avoids that.

---

### Q: What happens to the transaction when a @Transactional method calls an @Async method?
- The `@Async` method runs on a **different thread**, and Spring binds the transaction to the **current thread**.
  - So the async method **does not join** the caller's transaction.
  - If it needs one, it starts its own.

- That's also why ShopLite uses `@TransactionalEventListener` with `@Async`: it waits until the order's transaction has **committed** before sending the notification, so the async code never sees uncommitted data.

## AOP 6 — Custom annotation aspect (e.g. @LogExecutionTime) and pointcut expressions — execution, within, @annotation, args

**Answer:**
- The classic custom aspect is a **marker annotation** plus an **`@Around` advice** that matches it.
  - I define `@LogExecutionTime`, put it on the methods I care about, and write an aspect with the pointcut **`@annotation(...)`**.
  - The advice starts a timer, calls **`proceed()`**, and in a `finally` block records the duration, so it works even when the method throws.

- This approach is **opt-in and explicit**: a developer reading `OrderService` sees `@LogExecutionTime` on the method and knows something extra happens.
  - A broad signature pointcut like "every method in every service" is invisible from the class and easily matches too much.

- **Pointcut expressions** tell Spring which methods to advise.
  - The four I use are **`execution(...)`**, which matches by method signature, **`within(...)`**, which matches by package or class, **`@annotation(...)`**, which matches by an annotation on the method, and **`args(...)`**, which matches by argument types.
  - You combine them with `&&`, `||` and `!`.

**Key points:**
- **The annotation**:
  - **`@Target(ElementType.METHOD)`** says it can only go on methods.
  - **`@Retention(RetentionPolicy.RUNTIME)`** keeps it in the compiled class so Spring can see it at runtime, and **without it the pointcut never matches**.
  - Attributes make the annotation configurable, here a per-method slow threshold.
```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface LogExecutionTime {
    long warnAboveMs() default 500;
}
```

- **The aspect with annotation binding**:
  - Writing **`@annotation(logExecutionTime)`** with a **parameter name** instead of a type does two things.
  - It matches methods that carry the annotation, and it **passes the annotation instance** into the advice, so you can read `warnAboveMs()`.
  - The advice records a **Micrometer `Timer`**, which shows up in `/actuator/metrics` and Prometheus, so the data is useful in production and not only in logs.
```java
@Around("@annotation(logExecutionTime)")
public Object time(ProceedingJoinPoint pjp, LogExecutionTime logExecutionTime) throws Throwable {
    long start = System.nanoTime();
    try {
        return pjp.proceed();
    } finally {
        long ms = (System.nanoTime() - start) / 1_000_000;
        if (ms > logExecutionTime.warnAboveMs()) log.warn("SLOW {} took {} ms", pjp.getSignature().toShortString(), ms);
    }
}
```

- **`execution(...)` syntax**:
  - The pattern is `execution(modifiers? returnType declaringType.methodName(params) throws?)`.
  - **`*`** matches any one part, **`..`** in a package means "this package and all sub-packages", and **`(..)`** means "any number of parameters".
```java
execution(* com.shoplite.order.OrderService.placeOrder(..))  // one method, any args
execution(public * com.shoplite..*Service.*(..))             // every public method of every *Service under com.shoplite
execution(* com.shoplite..*.find*(Long))                     // methods starting with find, taking exactly one Long
```

- **`within`, `args` and `@within`**:
  - **`within(com.shoplite.order..*)`** matches every method of every class in that package and its sub-packages. It's often combined with another pointcut to **narrow** it down.
  - **`args(request)`** matches by the type of the argument passed in, and hands that argument to the advice (AOP 2).
  - **`@within(SomeAnnotation)`** matches every method of a class that **carries** that annotation, so one annotation on the class covers all its methods.
```java
@Pointcut("within(com.shoplite..*)")             void inShopLite() {}
@Pointcut("@within(org.springframework.stereotype.Service)") void inService() {}
@Around("inShopLite() && inService() && !execution(* get*(..))")   // combine and exclude
```

- **Named, reusable pointcuts**:
  - Declare a pointcut once on an empty method with **`@Pointcut`** and refer to it by name in the advice.
  - That keeps long expressions readable.
  - For pointcuts shared by several aspects, a common practice is a `CommonPointcuts` class with fully-qualified references like `com.shoplite.monitoring.CommonPointcuts.serviceLayer()`.

**Follow-ups:**

### Q: Why is @Retention(RUNTIME) required?
- The default retention is **`CLASS`**, which keeps the annotation in the `.class` file but **doesn't make it visible through reflection** at runtime.
  - Spring AOP checks annotations at runtime, so it simply doesn't see the annotation and the pointcut **never matches**, without any error.

- `SOURCE` retention is even weaker, because the compiler throws the annotation away.
  - It's only for compile-time tools like `@Override` or Lombok.

---

### Q: Would @LogExecutionTime work on a method that OrderService calls internally?
- No.
  - It's the **self-invocation** problem again (AOP 4): an internal call skips the proxy, so the timer never runs.
  - It also does nothing on `private` methods or on objects created with `new`.

- So I put the annotation on the **public entry points** of a bean, the methods that other beans call, such as `OrderService.placeOrder`.

---

### Q: Why not just use Micrometer's @Timed or @Observed?
- In a real project those are often the better choice: **`@Observed`** with Micrometer's `ObservedAspect` gives you a metric **and** a trace span with no custom code.
  - `@Timed` needs a `TimedAspect` bean to be registered.

- A custom aspect still makes sense when you need **your own behavior**, like a per-method slow threshold, extra log fields or a team-specific metric name.
  - It's also the standard interview exercise, because it shows you understand annotations, pointcuts and `proceed()`.

## AOP 7 — Ordering multiple aspects (@Order)

**Answer:**
- When several aspects match the same method, Spring runs them as a **chain of wrappers**, like layers of an onion.
  - You control the order by putting **`@Order(n)`** on the aspect **class**, or by having the aspect implement **`Ordered`**.
  - A **lower number means higher precedence**.

- The aspect with the highest precedence is the **outermost** layer: it runs **first on the way in** and **last on the way out**.
  - So with `@Order(1)` on `ExecutionTimeAspect` and `@Order(2)` on `OrderAuditAspect`, the timer starts before the audit's `@Before`, and it stops after the audit's `@After`, so the measured time includes the audit work.

- **Without `@Order`**, aspects default to the lowest precedence, and the order between them is **undefined**.
  - It can change between runs or Spring versions, so whenever the order matters, I set it explicitly.

**Key points:**
- **Lower number = outer layer**:
  - Precedence goes from `Ordered.HIGHEST_PRECEDENCE` (`Integer.MIN_VALUE`) to `Ordered.LOWEST_PRECEDENCE` (`Integer.MAX_VALUE`), and the latter is the default.
  - The order applies to the whole aspect class, so `@Order` goes **on the class**, not on an individual advice method.
```java
@Aspect @Component @Order(1)
public class ExecutionTimeAspect { ... }     // outer: wraps everything below

@Aspect @Component @Order(2)
public class OrderAuditAspect { ... }        // inner: runs inside the timer
```

- **The call flow for `placeOrder` with this order**:
```
ExecutionTimeAspect (@Order 1)  → start timer
  OrderAuditAspect (@Order 2)   → @Before "AUDIT attempt"
    TransactionInterceptor      → begin tx           (default LOWEST_PRECEDENCE → innermost)
      OrderService.placeOrder()
    TransactionInterceptor      → commit
  OrderAuditAspect              → @AfterReturning "AUDIT order placed", then @After "finished"
ExecutionTimeAspect             → stop timer, log "took N ms"
```

- **Your aspects vs `@Transactional`**:
  - The transaction interceptor also has an order, which is **`LOWEST_PRECEDENCE` by default**.
  - So an aspect with any smaller `@Order` value runs **outside** the transaction.
  - That's what I want for the audit: `AUDIT order placed` is logged only **after the commit has succeeded**, never for an order that is rolled back afterwards.
  - You can change the transaction's order with `@EnableTransactionManagement(order = ...)` if an aspect has to run inside the transaction.

- **Inside one aspect, you can't set the order**:
  - `@Order` on an advice method is **ignored**.
  - Different advice types always run in the fixed order from AOP 2: `@Around` → `@Before` → `@AfterReturning`/`@AfterThrowing` → `@After`.
  - But two advices of the **same type**, like two `@Before`s, run in no guaranteed order.
  - If that order matters, **move them into separate aspects**, each with its own `@Order`.

- **Typical real-world ordering**:
  - **Security** checks run outermost, so unauthorized calls are rejected before anything else happens.
  - Next come **metrics and tracing**, so they measure the full call.
  - **Retry** goes outside the **transaction**, so each attempt gets a fresh transaction (AOP 5).
  - **Auditing** usually sits outside the transaction, so it only records what was actually committed.

**Follow-ups:**

### Q: What happens if two aspects have the same @Order value?
- Their relative order is **undefined**, just like having no `@Order` at all.
  - Spring sorts by the order value, and it doesn't guarantee a stable tie-breaker.

- So give every aspect whose position matters its own distinct value.
  - Leaving gaps, like 10, 20 and 30, makes it easy to insert a new aspect later.

---

### Q: Does @Order on an aspect change the order of normal bean creation or injection?
- No.
  - On an aspect, `@Order` only decides its position in the **advice chain**.
  - It doesn't control **when beans are created**; that's driven by dependencies and `@DependsOn`.

- The same `@Order` annotation has other uses, like the order of beans in an injected `List<NotificationService>` or the order of filters.
  - It's one annotation applied to different sorting problems.

## AOP 8 — Spring AOP vs AspectJ

**Answer:**
- **Spring AOP** works with **proxies**:
  - At runtime Spring wraps beans, so it can only advise **method calls on Spring beans** that **go through the proxy** (not `private` methods).
  - It needs no extra build step, and it covers almost every real need: transactions, caching, security, logging and metrics.

- **AspectJ** is a full AOP framework that **weaves the aspect code directly into the class bytecode**.
  - It does this either at **compile time** with the `ajc` compiler or at **load time** with a JVM agent.
  - Because nothing depends on a proxy, it can advise **constructors, field access, `private`/`static`/`final` methods, self-invocation and objects created with `new`**.

- I use **Spring AOP by default**, because it's simpler and is enough for the methods that matter: the public service methods.
  - I'd only move to AspectJ when I really need to advise something a proxy can't reach, and that's rare in typical Spring Boot applications.

**Key points:**
- **Spring AOP borrows AspectJ's annotations, not its weaver**:
  - The `@Aspect`, `@Before` and `@Around` annotations and the pointcut language (`execution`, `within`, `@annotation`) all come from the **`aspectjweaver`** library, which `spring-boot-starter-aspectj` adds.
  - Spring only uses that library to **parse** the annotations and match pointcuts.
  - The advice itself still runs through proxies, which is why ShopLite's aspects need no special compiler.

- **Join point support, the main difference**:
  - Spring AOP supports only **method execution** join points.
  - AspectJ supports many more, including **method call**, **constructor execution**, **field get/set**, **static initialization** and **exception handler** join points.
  - So AspectJ can, for example, log every write to `Order.status`, which no proxy can intercept.

- **Weaving time**:
  - Spring AOP weaves at **runtime**, when the bean is created at startup, so there's no build change at all.
  - AspectJ **compile-time weaving** uses the `ajc` compiler, through a Maven plugin, to produce classes that already contain the advice.
  - AspectJ **load-time weaving (LTW)** starts the JVM with `-javaagent:aspectjweaver.jar` and changes classes as they are loaded. Spring can switch it on with `@EnableLoadTimeWeaving`.

- **The proxy limits disappear with AspectJ**:
  - Because the advice is part of the class's own bytecode, **self-invocation** (`this.placeOrder()`), **`private`/`final`** methods and **`new OrderService(...)`** objects are all advised.
  - In Spring, `@Transactional(mode = AdviceMode.ASPECTJ)` uses AspectJ for transactions for exactly this reason.
  - AspectJ also makes `@Configurable` possible, which injects Spring beans into objects created with `new`.

- **Performance**:
  - AspectJ has **no proxy overhead**, because the advice is ordinary compiled code, so it's slightly faster per call.
  - In a typical Spring app the difference is **negligible** compared to database and network calls, so performance alone is rarely a reason to switch.

**Follow-ups:**

### Q: When would you actually choose AspectJ over Spring AOP?
- When you must advise something proxies can't reach: **self-invoked** methods you can't refactor, **`private`** methods, **domain objects** created with `new` (like JPA entities), or **field access**.

- Also when you need to advise a **large number** of fine-grained join points, where proxy overhead might add up.
  - For everyday cross-cutting concerns on service methods, Spring AOP stays the simpler and more common choice.

---

### Q: If Spring AOP uses AspectJ annotations, why is it not "real" AspectJ?
- Spring reuses the **annotation style** and the **pointcut expression parser** from AspectJ, so the code looks the same.
  - It does **not** use AspectJ's **weaver**, the part that rewrites bytecode.

- So in Spring AOP, an expression like `call(...)` or `get(...)` isn't supported, and Spring rejects it at startup, because a proxy can only intercept method executions.
