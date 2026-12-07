# Spring AOP — Notes

## AOP 1 — What is AOP, what problems it solves, and terminology (aspect, advice, join point, pointcut, target, weaving)

**Answer:**
- **AOP (Aspect-Oriented Programming)** lets you write logic that applies to many classes **in one place** and attach it to methods **without changing their code**. That kind of logic is called a **cross-cutting concern**, because it cuts across every layer: logging, transactions, security checks, metrics, caching and retries.

- Without AOP, every service method repeats the same boilerplate. Think of starting a timer, opening a transaction and checking a role before the real business logic even begins. That causes **code tangling**, where one method mixes several concerns, and **code scattering**, where the same concern is copy-pasted into dozens of classes.

- In Spring, AOP is implemented with **runtime proxies**. Spring wraps the bean in a proxy, the proxy runs the extra logic around the method call, and then it delegates to the real object. That's exactly how `@Transactional`, `@Cacheable`, `@Async` and `@PreAuthorize` work.

**Key points:**
- **Cross-cutting concern, in ShopLite terms**: `OrderService.placeOrder`, `ProductService.createProduct` and `InventoryService.reserve` all need **timing**, **logging** and a **transaction**. Without AOP, each method has its own try/finally timing code. With AOP, you write that code once in an aspect, and the methods only contain business logic.
```java
// without AOP — repeated in every method
long start = System.nanoTime();
try { /* business logic */ }
finally { log.info("placeOrder took {} ms", (System.nanoTime() - start) / 1_000_000); }
```

- **Aspect and advice**: an **aspect** is the class that holds the cross-cutting logic. In Spring it's a bean annotated with `@Aspect` and `@Component`. An **advice** is one method inside the aspect, and it's the actual code that runs. Its annotation (`@Before`, `@AfterReturning`, `@Around` …) says **when** it runs relative to the target method.
```java
@Aspect
@Component
public class OrderAuditAspect {                       // aspect
    @AfterReturning("execution(* com.shoplite.order.OrderService.placeOrder(..))")
    public void audit() { log.info("order placed"); } // advice
}
```

- **Join point and pointcut**: a **join point** is a point in the program where an advice *could* run. In Spring AOP that's always a **method execution** on a Spring bean. A **pointcut** is an expression that **selects which join points** an advice applies to. Examples are `execution(...)`, which matches by method signature, and `@annotation(...)`, which matches methods carrying a given annotation.
```java
@Pointcut("execution(* com.shoplite..*Service.*(..))")  // every method of every *Service in com.shoplite
public void serviceMethods() {}
```

- **Target and proxy**: the **target** is the original bean whose method is being advised, for example the real `OrderService` object. The **proxy** is the wrapper Spring creates around it, and that proxy is what gets injected into `OrderController`. So when the controller calls `orderService.placeOrder()`, it actually calls the proxy, which runs the advice and then calls the target.

- **Weaving**: **weaving** means linking aspects to targets so that the advice actually runs. Spring AOP weaves at **runtime**, by creating proxies when the beans are created at startup. **AspectJ** can also weave at **compile time** or **load time** by changing the bytecode, which is more powerful but needs an extra compiler or agent (AOP 8).

- **One-sentence summary to remember**: the **aspect** is the class, an **advice** is *what* runs and *when*, a **pointcut** is *where* it runs, a **join point** is one matched method call, the **target** is the real bean, and **weaving** is how Spring connects them (with proxies at runtime).

**Follow-ups:**

### Q: Give real examples of AOP you already use in Spring without writing an aspect.
- **`@Transactional`** opens a transaction before the method and commits or rolls back after it, all done by a proxy. **`@Cacheable`** checks the cache before calling the method and skips the call on a hit.

- **`@Async`** submits the method to a thread pool instead of running it on the caller's thread, and **`@PreAuthorize`** checks the user's roles before the method runs. All of these work only through calls that go **through the proxy** (AOP 4 and AOP 5).

---

### Q: When should you NOT use AOP?
- Don't use it for **business logic**, like calculating an order total or deciding a discount, because that logic becomes invisible when you read the service class. AOP is for **technical concerns** that are the same everywhere.

- Also avoid overly broad pointcuts such as `execution(* *(..))`. They match far more methods than you intended, they make debugging hard and they add proxy overhead to beans that don't need it.

---

### Q: What's the difference between a join point and a pointcut?
- A **join point** is a single concrete place where advice can run. In Spring that's one specific method execution, for example the call to `OrderService.placeOrder(request)`.

- A **pointcut** is the **rule** that matches a set of join points, for example "every public method in a class ending with `Service`". So a pointcut is like a query, and join points are the rows it returns.

## AOP 2 — Advice types and when to use each; why @Around is most powerful, forgetting proceed(), JoinPoint vs ProceedingJoinPoint

**Answer:**
- Spring AOP has **five advice types**, and each one says **when** the aspect code runs relative to the target method. **`@Before`** runs before it, **`@AfterReturning`** runs only when it returns normally, **`@AfterThrowing`** runs only when it throws, **`@After`** always runs like a `finally` block, and **`@Around`** wraps the whole call.

- I pick the **weakest advice that does the job**, because it's simpler and harder to get wrong. For example, an audit log of placed orders is `@AfterReturning`, alerting on failures is `@AfterThrowing`, and timing or retrying a method needs `@Around`.

- **`@Around`** is the most powerful because it decides **whether, when and how** the target runs. It gets a **`ProceedingJoinPoint`** and must call **`proceed()`** to run the method. If you forget to call it, the real method never runs and the caller gets `null`.

**Key points:**
- **`@Before`**: it runs before the method and gets a **`JoinPoint`**, which gives you the method signature and the arguments. It can't stop the call, except by throwing an exception, and that's how a validation or permission check would block it. In ShopLite I use it to log every order attempt.
```java
@Before("execution(* com.shoplite.order.OrderService.placeOrder(..)) && args(request)")
public void beforePlaceOrder(JoinPoint jp, PlaceOrderRequest request) {
    log.info("{} called for {}", jp.getSignature().getName(), request.customerEmail());
}
```

- **`@AfterReturning`** and **`@AfterThrowing`**: the **`returning`** attribute binds the method's return value to an advice parameter, and the **`throwing`** attribute binds the exception. The parameter type also **filters** the advice: `ProductNotFoundException ex` would only match that exception. `@AfterThrowing` **does not swallow** the exception, so it still reaches the caller and the `@RestControllerAdvice`.
```java
@AfterReturning(pointcut = "...placeOrder(..))", returning = "order")
public void placed(OrderResponse order) { log.info("Order {} placed, total {}", order.id(), order.total()); }

@AfterThrowing(pointcut = "...placeOrder(..))", throwing = "ex")
public void failed(Exception ex) { log.warn("placeOrder failed: {}", ex.getMessage()); }
```

- **`@After`**: it runs **whether the method returned or threw**, just like `finally`, so it's for cleanup such as clearing an MDC key. It can't see the return value or the exception. Since **Spring 5.2.7**, inside one aspect, `@After` runs **after** `@AfterReturning` and `@AfterThrowing`.

- **`@Around` and `proceed()`**: the advice receives a **`ProceedingJoinPoint`**, calls **`proceed()`** to run the target and **returns its result**. Because it controls the call, it can measure time, retry, cache, change the arguments with `proceed(newArgs)`, or change the return value. Two common bugs are **forgetting `proceed()`**, so the method silently never runs, and **not returning the result**, so the caller gets `null`. The advice must also **declare `throws Throwable`** or handle what `proceed()` throws.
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

- **`JoinPoint` vs `ProceedingJoinPoint`**: **`JoinPoint`** is read-only information about the intercepted call, with `getSignature()`, `getArgs()` and `getTarget()`, and it can be the first parameter of any advice. **`ProceedingJoinPoint`** extends it and adds **`proceed()`**, so it's **only allowed in `@Around`**, because only `@Around` is responsible for running the method.

- **Execution order in one aspect**, for a successful call: `@Around` (code before `proceed()`) → `@Before` → **target method** → `@AfterReturning` → `@After` → `@Around` (code after `proceed()`). For a failing call, `@AfterThrowing` replaces `@AfterReturning`.

**Follow-ups:**

### Q: Why not use @Around for everything, since it can do it all?
- `@Around` is easy to break: forgetting `proceed()`, swallowing the exception in a `catch`, or returning the wrong value all change the method's behavior. With `@AfterReturning`, the framework handles the call and the result for you, so those bugs can't happen.

- A narrow advice type also **documents your intent**. Someone reading `@AfterThrowing` knows immediately that it only reacts to failures and can't change the result.

---

### Q: Can @AfterThrowing stop the exception or turn it into a different response?
- No. `@AfterThrowing` only **observes** the exception, and after it finishes, the same exception keeps propagating to the caller. It can throw a *different* exception, which replaces the original one, but it can't make the method return normally.

- To actually **recover**, for example by returning a fallback value, you need `@Around` with a `try/catch` around `proceed()`. For HTTP responses, a `@RestControllerAdvice` is the right place, not an aspect.

---

### Q: Can @Around call proceed() more than once?
- Yes. Each `proceed()` call runs the target method again, and that's how retry logic works: catch the exception and call `proceed()` again, up to a limit. Spring's **`@Retryable`** is built on exactly this idea.

- Be careful with **non-idempotent** methods such as `placeOrder`. Retrying a call that already charged the card would charge it twice.

## AOP 3 — How Spring AOP works internally — JDK proxy vs CGLIB

**Answer:**
- At startup, Spring checks every bean against the pointcuts of all aspects, including the built-in ones behind `@Transactional` and `@Async`. When a bean matches, Spring **wraps it in a proxy** and registers the **proxy** in the context instead of the original object. Every other bean that injects it gets the proxy, so each call goes through the proxy's advice chain first and then reaches the real object.

- Spring can build that proxy in two ways. A **JDK dynamic proxy** is a generated class that **implements the bean's interfaces**, and **CGLIB** generates a **subclass** of the bean's class that overrides its methods.

- **Spring Boot uses CGLIB by default** (`spring.aop.proxy-target-class=true`), even when the bean has an interface. Plain Spring Framework uses a JDK proxy when there's an interface and falls back to CGLIB only when there isn't one.

**Key points:**
- **Where proxies get created**: Spring uses a special **`BeanPostProcessor`**, a hook that can modify or replace each bean right after it's initialized. After `OrderService` is created and its dependencies are injected, this post-processor sees that `OrderService` has `@Transactional` methods and matches `OrderAuditAspect`'s pointcut, so it returns a proxy instead. That's why `OrderController` receives `OrderService$$SpringCGLIB$$0` and not `OrderService` itself.

- **JDK dynamic proxy**: it's built into the JDK (`java.lang.reflect.Proxy`) and creates a class like `jdk.proxy2.$Proxy87` that **implements the interface only**. It's **not** a subclass of the bean's class, so it can only be injected **by the interface type**. If `FakePaymentGateway` were JDK-proxied, injecting `PaymentGateway` would work, but injecting `FakePaymentGateway` would fail.
```java
PaymentGateway gateway = ctx.getBean(PaymentGateway.class);          // OK — proxy implements the interface
FakePaymentGateway fake = ctx.getBean("fakePaymentGateway", FakePaymentGateway.class);
// BeanNotOfRequiredTypeException: ... but was actually of type 'jdk.proxy2.$Proxy87'
```

- **CGLIB proxy**: Spring generates a **subclass at runtime** (`OrderService$$SpringCGLIB$$0`) that overrides each method to run the advice and then call the real bean. CGLIB is repackaged inside `spring-core`, so it needs no extra dependency. Because the proxy **is an `OrderService`**, it can be injected by the class type or by the interface type.

- **CGLIB limits come from subclassing**: it **can't proxy a `final` class**, because a final class can't be subclassed, so the app fails at startup. It **can't override `final`, `private` or `static` methods** either, so those methods run **without any advice**, silently. This is why `@Transactional` on a `private` method does nothing (AOP 4).

- **Why Boot defaults to CGLIB**: with JDK proxies, injecting a bean by its **concrete class** fails at runtime, and that confused many developers. CGLIB works for both styles of injection, so Boot 2.0 made it the default. You can switch back with `spring.aop.proxy-target-class=false`, but there's rarely a reason to.
```yaml
spring:
  aop:
    proxy-target-class: false   # JDK proxies for beans with interfaces; CGLIB only when there is no interface
```

- **Checking at runtime**: **`AopUtils`** tells you whether a bean is a proxy and which kind it is, and `AopUtils.getTargetClass` returns the real class behind it. In the debugger you can also simply look at the injected field's class name.
```java
AopUtils.isAopProxy(bean);        // true for both kinds
AopUtils.isCglibProxy(bean);      // OrderService$$SpringCGLIB$$0
AopUtils.isJdkDynamicProxy(bean); // jdk.proxy2.$Proxy87
```

**Follow-ups:**

### Q: Why does OrderService stay a CGLIB proxy even with proxy-target-class=false?
- `OrderService` doesn't implement any interface, and a JDK proxy can only implement interfaces. So Spring has no choice and **falls back to CGLIB** for it.

- The `proxy-target-class=false` setting only changes beans that **do** have interfaces, such as `FakePaymentGateway implements PaymentGateway`.

---

### Q: Is the bean's constructor called twice with CGLIB?
- Not anymore. Old CGLIB proxies called the constructor once for the real bean and again for the proxy subclass. Since **Spring 4**, Spring creates the proxy instance with **Objenesis**, a library that creates objects **without calling the constructor**.

- So constructor injection and the logic inside constructors run only once, for the real bean. The proxy's own fields stay empty, because it **delegates** every call to the real bean.

---

### Q: Does a proxy affect performance?
- Each call through a proxy adds a small overhead for the advice chain, but it's **microseconds**. That's negligible compared to a database query or an HTTP call, which is what services usually do.

- The real cost is in **behavior** rather than speed. Calls that skip the proxy, like self-invocation or `private` methods, silently lose `@Transactional`, `@Async` and your aspects.
