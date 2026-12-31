# Spring REST — Notes

## REST 1 — What is REST? Constraints, resources, URL design

**Answer:**
- REST stands for **Representational State Transfer**.
  - It's an **architectural style** for building web APIs on top of HTTP, not a protocol or a framework.
  - The core idea is that I model my system as **resources**, like products and orders, and give each one a **URL**.

- The client works with those resources using the **standard HTTP methods**.
  - **GET** reads, **POST** creates, **PUT/PATCH** update, and **DELETE** removes.
  - The data goes back and forth as a **representation** of the resource, usually **JSON**, and the server answers with **standard status codes** like 200, 201 or 404.

- What makes an API truly RESTful are a few **constraints**.
  - The most important one is that it's **stateless**: every request carries everything the server needs, like the auth token, so any instance can handle it and the API **scales easily**.
  - The others are a **uniform interface**, **cacheable** responses, a **client-server** split and a **layered system**.

**Key points:**
- **Resources and URLs**:
  - Each thing the API offers, like a product, is a **resource** with its own URL, such as `/api/products/{id}`.
  - The URL says **what** you're working with, and the **HTTP method** says **what to do** with it.
  - So verbs like `/getProduct` don't belong in the path.
```http
GET    /api/products        → 200 OK           (list)
GET    /api/products/1      → 200 OK           (single resource)
POST   /api/products        → 201 Created      (new resource)
DELETE /api/products/1      → 204 No Content
GET    /api/products?page=0&size=20&sort=price   (filtering and paging via query params)
```

- **Representations**:
  - The client never gets the product object itself, only a **copy of its data** in some format, usually **JSON**.
  - That copy is called a **representation**.
  - The **`Content-Type`** header says what format is being sent, and **`Accept`** says what format the client wants back.
  - In Spring, **`HttpMessageConverter`s** do the conversion.

- **Stateless**:
  - The server **doesn't remember** the client between requests.
  - Each request brings everything it needs, usually a token in the **`Authorization`** header.
  - So if there are three copies of the app behind a load balancer, **any copy can answer any request**, and adding more copies is easy.

- **Uniform interface**:
  - Every resource follows the **same rules**: GET always reads, DELETE always removes, 404 always means "not found".
  - Because of that, clients, proxies and gateways know how to treat any request.
  - For example, they know a **GET is safe** to retry or cache.

- **Cacheable**:
  - A response says whether it may be cached and for how long, with headers like **`Cache-Control`** and **`ETag`**.
  - Then data that's read often doesn't have to come from the server every time, which makes the API **faster** and the server **less busy**.

- **Client–server and layered system**:
  - The frontend and backend are separate, so each can **change on its own**.
  - Things like an **API gateway, load balancer or CDN** can sit in between without the client noticing.
  - **Code on demand** (the server sending runnable code) is the sixth rule and the only **optional** one.

**Follow-ups:**

### Q: When would you not use REST?
- **GraphQL** fits when clients need **flexible queries** and want exactly the fields they ask for in one call, like a mobile app with many screens.

- **gRPC** fits **fast service-to-service** calls, using binary Protobuf and HTTP/2.
  - **Messaging** (Kafka, RabbitMQ) fits when the caller **doesn't need an immediate answer**.
  - REST stays the default for **public and CRUD-style APIs**.

## REST 2 — Safe vs idempotent methods; why idempotency matters

**Answer:**
- A **safe** method is **read-only**: it must not change any state on the server.
  - **GET, HEAD and OPTIONS** are safe.

- An **idempotent** method gives the **same server state** whether the request is sent **once or many times**.
  - All safe methods are idempotent, and so are **PUT** and **DELETE**.
  - **POST** is not idempotent, and **PATCH** isn't guaranteed to be.

- This matters because networks fail, and clients, gateways and HTTP libraries **retry requests automatically**.
  - Retrying an idempotent request is harmless.
  - Retrying a POST can create a **duplicate order or a double payment**, so POST needs extra protection, such as an **idempotency key**.

**Key points:**
- **Method overview**:

| Method | Safe | Idempotent |
|---|---|---|
| GET, HEAD, OPTIONS | Yes | Yes |
| PUT | No | Yes |
| DELETE | No | Yes |
| POST | No | No |
| PATCH | No | Not guaranteed |

- **Idempotency is about server state, not the response**:
  - The first `DELETE /api/products/3` returns **204**, and a repeat returns **404**.
  - The method is still idempotent, because after both calls the product is **gone**.

- **Why PUT is idempotent and POST isn't**:
  - PUT **replaces** the resource with the state in the request, so repeating it yields the same result.
  - POST **creates a new resource** each time, so two identical POSTs produce **two records**.
```http
PUT  /api/products/1  {"name":"Keyboard","price":39.99}   → same product, same state every time
POST /api/products    {"name":"Monitor","price":199.99}   → id 3, then id 4 on retry
```

- **PATCH depends on the operation**: "set the price to 39.99" is idempotent, while "**increase stock by 5**" is not, because each repeat changes the result.

- **Retries in practice**:
  - HTTP clients, API gateways and resilience libraries like **Resilience4j** retry **idempotent methods** safely.
  - POST should **never be retried blindly**.

**Follow-ups:**

### Q: How do you make a POST safe to retry?
- The client sends a unique **`Idempotency-Key`** header with the request.
  - The server **stores the key with the result**, and if the same key arrives again it **returns the stored response** instead of creating a new record.

- This is how payment APIs like **Stripe** prevent double charges.
  - It's covered in detail in REST 4.

---

### Q: Why should a GET endpoint never change data?
- Because everyone in the chain treats GET as safe.
  - **Browsers prefetch** links, **crawlers** follow them, and **caches and retries** may repeat them.

- An endpoint like `GET /orders/42/cancel` could therefore cancel orders **without any user action**.
  - State changes belong in **POST, PUT, PATCH or DELETE**.

## REST 3 — PUT vs PATCH vs POST

**Answer:**
- **POST** creates a **new** resource.
  - Each call creates another one, so it's **not idempotent**.

- **PUT** **replaces the whole** resource.
  - Fields you don't send are lost, and repeating it gives the same result, so it's **idempotent**.

- **PATCH** **updates only the fields you send**.
  - Everything else stays the same.

**Key points:**
- **Comparison**:

| | POST | PUT | PATCH |
|---|---|---|---|
| Purpose | Create | Replace whole resource | Update some fields |
| Target URI | Collection `/products` | Resource `/products/1` | Resource `/products/1` |
| Body | New resource, no id | **Complete** resource | **Only changed** fields |
| Idempotent | No | Yes | Not guaranteed |
| Typical response | 201 + Location | 200 (or 204) | 200 (or 204) |

- **PUT vs PATCH with the same body**: PUT wipes the fields you didn't send, while PATCH keeps them.
```http
PUT   /api/products/1  {"price":39.99}   → {"id":1,"name":null,"price":39.99}
PATCH /api/products/1  {"price":39.99}   → {"id":1,"name":"Keyboard","price":39.99}
```

- **Easy way to remember**: **POST** is "New File", **PUT** is overwriting the file, and **PATCH** is editing one line.

**Follow-ups:**

### Q: Can POST be used for updates?
- Technically yes, and it's used for **actions** that don't fit CRUD, such as `POST /api/orders/42/cancel`, which **triggers a process** rather than editing fields.

- For plain field updates, PUT or PATCH is preferred, because their **semantics are clear** and PUT is **safe to retry**.

## REST 4 — Making POST idempotent (idempotency keys)

**Answer:**
- POST isn't idempotent, so if a client **retries** after a timeout, it can create a **duplicate order** or charge a card twice.

- The fix is an **idempotency key**: the client generates a unique ID (usually a **UUID**) and sends it in an **`Idempotency-Key`** header.

- The server **stores the key with the result**.
  - If the same key arrives again, it **returns the stored result** instead of processing the request a second time.

**Key points:**
- **Flow**:
  1. The client creates a UUID **once per user action**, such as one click on "Place order".
  2. The server checks whether it has **seen the key before**.
  3. For a **new key**, it processes the request and saves the key with the response.
  4. For a **known key**, it returns the **saved response**, so no new order is created.
```http
POST /api/orders
Idempotency-Key: 7f3c9a2e-1b4d-4e8f-9a6b-2c5d8e1f0a3b
{"customerEmail":"alice@shoplite.com","product":"keyboard"}
```

- **The client reuses the same key for retries**, and a **new action gets a new key**.
  - If the client generated a new key on every retry, the protection would be gone.

- **Where to store keys**:
  - In production, a **database table with a unique constraint** on the key, or **Redis**, with an **expiry** (for example 24 hours).
  - An in-memory map works only for a single instance and is lost on restart.

- **Concurrent duplicates**:
  - Two identical requests can arrive **at the same moment**.
  - The check-and-save must be **atomic**, such as a DB unique constraint or Redis `SET NX`, so only one of them is processed.

- **Same key with a different body**:
  - This is a client bug.
  - The server should reject it, typically with **422 Unprocessable Content**, instead of returning the old result.

**Follow-ups:**

### Q: Why not just detect duplicates by comparing the order details?
- Two orders with the **same details can be legitimate**, for example a customer buying the same keyboard twice on purpose.
  - Only the client knows whether a request is a **retry or a new action**, and the idempotency key is how it tells the server.

---

### Q: Where have you seen this in real systems?
- **Payment APIs** like **Stripe** and PayPal require an idempotency key on charge requests, which is why a retry never charges twice.

- The same idea appears in messaging as **idempotent consumers**, which record processed message IDs so a redelivered message isn't applied twice.

## REST 5 — Key status codes

**Answer:**
- Status codes tell the client **what happened** without it having to read the body.
  - **2xx** means success, **4xx** means the **client** made a mistake, and **5xx** means the **server** failed.

- The ones I use most are **200** OK, **201** Created, **204** No Content, **400** Bad Request, **401** Unauthorized, **403** Forbidden, **404** Not Found, **409** Conflict, and **500** Internal Server Error.

- The classic interview pair is **401 vs 403**. 401 means **"I don't know who you are"**, and 403 means **"I know who you are, but you're not allowed."**

**Key points:**
- **Quick reference**:

| Code | Meaning | Typical use |
|---|---|---|
| **200** OK | Success with a body | GET, PUT, PATCH |
| **201** Created | New resource created | POST, with a **`Location`** header |
| **204** No Content | Success, no body | DELETE |
| **400** Bad Request | Request is malformed | Invalid JSON, wrong type (`/products/abc`) |
| **401** Unauthorized | **Not authenticated** | Missing or invalid credentials |
| **403** Forbidden | **Authenticated, but not allowed** | Wrong role |
| **404** Not Found | Resource doesn't exist | `GET /products/99` |
| **409** Conflict | Clashes with current state | Duplicate email, version conflict |
| **422** Unprocessable Content | Valid JSON, but breaks business rules | Quantity is negative |
| **500** Internal Server Error | Unexpected server bug | Unhandled exception |

- **401 vs 403**:
  - **401** is about **authentication** (who are you?), so the fix is to log in or send a valid token.
  - **403** is about **authorization** (what may you do?), so logging in again won't help.

- **400 vs 422**:
  - **400** means the server **couldn't read** the request, such as broken JSON or a wrong type.
  - **422** means it **could read it**, but the data **fails validation or business rules**.
  - Spring returns **400** for validation errors by default, and many teams keep it that way.

- **A missing resource must be 404, not 500**: a 500 tells the client "the server is broken" and triggers alerts, when really the client asked for something that **doesn't exist**.

**Follow-ups:**

### Q: Why not always return 200 with an error message in the body?
- Clients, **gateways, monitoring and retry logic** all rely on the status code.
  - A "200 with an error" looks successful to all of them, so failures go **unnoticed** and caches may even **store the error**.

---

### Q: When would you return 404 instead of 403?
- When even **revealing that the resource exists** is a security risk.
  - For example, if a user asks for another customer's order, returning **404** hides that the order exists at all.
  - GitHub does this for private repositories.

## REST 6 — @RestController vs @Controller + @ResponseBody

**Answer:**
- **`@RestController`** is simply **`@Controller` + `@ResponseBody`** combined into one annotation.

- With plain **`@Controller`**, a returned String is treated as a **view name**, such as a Thymeleaf template, and Spring renders an **HTML page**.

- With **`@ResponseBody`** (or `@RestController`), the return value is **written directly into the response body**, as JSON for objects or plain text for Strings.
  - That's what REST APIs need.

**Key points:**
- **Same method, different result**:
```java
@Controller
class PageController {
    @GetMapping("/hello")
    String hello() { return "hello"; }      // renders the template hello.html
}

@RestController
class ApiController {
    @GetMapping("/hello")
    String hello() { return "hello"; }      // response body is the text: hello
}
```

- **Who converts the return value**:
  - With `@ResponseBody`, Spring uses an **`HttpMessageConverter`**.
  - **Jackson** turns objects into **JSON**, and Strings are written as **plain text**.

- **When to use which**:
  - **`@RestController`** for **REST APIs** (JSON), and **`@Controller`** for **server-rendered web pages** (Thymeleaf, JSP).
  - In modern apps with a React or Angular frontend, almost all controllers are `@RestController`.

- **Mixing in one class**: a `@Controller` can still return data from a single method by putting **`@ResponseBody` on that method only**.

**Follow-ups:**

### Q: What happens if you forget @ResponseBody on a @Controller method that returns a String?
- Spring treats the String as a **view name** and tries to find a template with that name.
  - If there's no template engine, it fails with a **"Circular view path"** error and a **500**, because it tries to forward back to the same URL.

## REST 7 — @PathVariable vs @RequestParam vs @RequestBody vs @RequestHeader; @RequestMapping shortcuts, consumes/produces

**Answer:**
- **`@PathVariable`** reads a value from the **URL path** and identifies **which resource**, as in `/products/{id}`.
  - **`@RequestParam`** reads **query parameters**, as in `?name=key&maxPrice=50`, usually for **filtering, sorting and paging**.

- **`@RequestBody`** converts the **JSON body** into a Java object, for POST, PUT and PATCH.
  - **`@RequestHeader`** reads an **HTTP header**, such as `Idempotency-Key` or `Authorization`.

- **`@GetMapping`, `@PostMapping`** and the others are **shortcuts** for `@RequestMapping(method = ...)`.
  - **`consumes`** restricts which request **Content-Type** a method accepts, and **`produces`** declares which response format it returns.

**Key points:**
- **`@PathVariable`**: reads part of the URL path.
```java
@GetMapping("/products/{id}")                       // GET /products/1
Product get(@PathVariable Long id) { ... }          // id = 1
```

- **`@RequestParam`**: reads a query parameter, and can be optional.
```java
@GetMapping("/products")                            // GET /products?maxPrice=50
List<Product> list(@RequestParam(required = false) BigDecimal maxPrice) { ... }
```

- **`@RequestBody`**: converts the JSON body into an object.
```java
@PostMapping("/products")                           // body: {"name":"Mouse","price":19.99}
Product create(@RequestBody CreateProductRequest request) { ... }
```

- **`@RequestHeader`**: reads an HTTP header.
```java
@PostMapping("/orders")                             // header: Idempotency-Key: 7f3c...
Order place(@RequestHeader("Idempotency-Key") String key) { ... }
```

- **Shortcuts**: `@GetMapping` is the short form of `@RequestMapping(method = GET)`.
```java
@RequestMapping(value = "/products", method = RequestMethod.GET)   // long form
@GetMapping("/products")                                            // same thing
```

- **`consumes` / `produces`**: restrict the request and response formats.
```java
@PostMapping(path = "/products",
             consumes = MediaType.APPLICATION_JSON_VALUE,   // other Content-Type → 415
             produces = MediaType.APPLICATION_JSON_VALUE)   // other Accept       → 406
```

- **All four in one request**:
```http
PUT /api/products/1?notify=true          ← 1 = @PathVariable, notify = @RequestParam
Idempotency-Key: 7f3c...                 ← @RequestHeader
{"name":"Keyboard","price":39.99}        ← @RequestBody
```
```java
@PutMapping("/{id}")
ResponseEntity<Product> replace(@PathVariable Long id,
                                @RequestParam(defaultValue = "false") boolean notify,
                                @RequestHeader("Idempotency-Key") String key,
                                @RequestBody UpdateProductRequest body) { ... }
```

- **Required by default**:
  - `@PathVariable`, `@RequestParam`, `@RequestHeader` and `@RequestBody` are all **required** unless I set **`required = false`** or a **`defaultValue`**.
  - A missing required value gives **400 Bad Request**.

- **Path vs query, the rule of thumb**:
  - The **path identifies** a resource (`/products/1`), and the **query filters** a collection (`/products?maxPrice=50`).
  - Filters belong in the query because they're **optional** and can be **combined**.

- **consumes and produces**:
  - `consumes = "application/json"` makes Spring reject other request types with **415 Unsupported Media Type**.
  - `produces = "application/json"` makes it reject clients that only `Accept` other formats with **406 Not Acceptable**.

- **Shortcuts**:
  - `@GetMapping`, `@PostMapping`, `@PutMapping`, `@PatchMapping` and `@DeleteMapping` are cleaner than `@RequestMapping(method = RequestMethod.GET)`.
  - **`@RequestMapping`** on the **class** sets the shared base path, such as `/api/products`.

**Follow-ups:**

### Q: Why does `@PathVariable Long id` sometimes fail with "parameter name information not available"?
- Without a name like `@PathVariable("id")`, Spring uses the **Java parameter name**, and it can only see that name if the code was compiled with the **`-parameters`** flag.
  - The Spring Boot parent POM sets it, but some IDE or custom builds don't.
  - The error shows up **when the request arrives**, as a 500.

## REST 8 — ResponseEntity vs @ResponseStatus

**Answer:**
- **`ResponseEntity`** gives **full control** over the response: the **status, headers and body**, decided at **runtime** in code.

- **`@ResponseStatus`** sets a **fixed status** with an annotation, either on a **controller method** or on an **exception class**.

- I use **`ResponseEntity`** when the status **depends on logic** or I need **headers**, like **201 + Location**.
  - I use **`@ResponseStatus`** for simple cases, like a DELETE that always returns **204**, or an exception that always means **404**.

**Key points:**
- **ResponseEntity**: status and headers are chosen in code.
```java
@PostMapping
ResponseEntity<Product> create(@RequestBody CreateProductRequest request) {
    Product created = service.create(request);
    return ResponseEntity.created(location).body(created);   // 201 + Location header
}
```

- **@ResponseStatus on a method**: the same status **every time** the method succeeds, and the method can return the object or `void` directly.
```java
@DeleteMapping("/{id}")
@ResponseStatus(HttpStatus.NO_CONTENT)                        // always 204
void delete(@PathVariable Long id) { service.delete(id); }
```

- **@ResponseStatus on an exception**: when this exception is thrown anywhere, Spring returns that status **automatically**.
```java
@ResponseStatus(HttpStatus.NOT_FOUND)
class ProductNotFoundException extends RuntimeException { ... }
```

- **Comparison**:

| | ResponseEntity | @ResponseStatus |
|---|---|---|
| Status | Decided at **runtime** | **Fixed** at compile time |
| Headers | Yes (Location, ETag, ...) | No |
| Code style | More verbose | Cleaner method signatures |
| Best for | 201 + Location, conditional status | 204 on DELETE, exception → 404 |

- **Third option, `ResponseStatusException`**:
  - `throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found")` sets the status **without a custom exception class**.
  - It's handy for quick cases, but it ties the code to HTTP.

**Follow-ups:**

### Q: Is @ResponseStatus on exceptions a good practice in larger apps?
- It's fine for simple apps, but it puts **HTTP details into domain exceptions**.
  - Larger apps usually throw **plain domain exceptions** and map them to status codes in **one central `@RestControllerAdvice`**, which also returns a consistent **ProblemDetail** body (REST 13).

## REST 9 — HttpMessageConverter and content negotiation

**Answer:**
- An **`HttpMessageConverter`** converts between **Java objects and the HTTP body**.
  - It **reads** the request body into an object for `@RequestBody`, and **writes** the return value into the response for `@ResponseBody`.

- Spring picks the converter based on the **headers**.
  - The request's **`Content-Type`** says what format is being **sent**, and the **`Accept`** header says what format the client wants **back**.
  - Choosing the response format this way is called **content negotiation**.

- Spring Boot **auto-registers converters** based on the classpath.
  - **Jackson** for JSON is always there with the web starter, and adding the **Jackson XML** library automatically enables XML too, **without any code changes**.

**Key points:**
- **Common converters**:

| Converter | Handles |
|---|---|
| `StringHttpMessageConverter` | `String` ↔ `text/plain` |
| **`JacksonJsonHttpMessageConverter`** | Objects ↔ **JSON** |
| `JacksonXmlHttpMessageConverter` | Objects ↔ **XML** (when the XML library is present) |
| `ByteArrayHttpMessageConverter` | `byte[]` ↔ files, binary data |

- **How the response format is chosen**:
  - Spring compares the client's **`Accept`** header with what the method can **`produce`** and what the converters support, then uses the **best match**.
  - If nothing matches, it returns **406 Not Acceptable**.
```http
GET /api/products/1   Accept: application/json  →  {"id":1,"name":"Keyboard",...}
GET /api/products/1   Accept: application/xml   →  <Product><id>1</id>...</Product>
GET /api/products/1   Accept: text/csv          →  406 Not Acceptable
```

- **Reading the request**:
  - For `@RequestBody`, Spring picks the converter that matches the request's **`Content-Type`**.
  - If none can read it, or `consumes` rejects it, the result is **415 Unsupported Media Type**.

- **Enabling XML in Boot** takes just one dependency.
  - Boot sees the library and **registers the XML converter automatically**.
```xml
<dependency>
    <groupId>tools.jackson.dataformat</groupId>
    <artifactId>jackson-dataformat-xml</artifactId>
</dependency>
```

- **What changed in Boot 4 / Spring 7**:
  - The default is now **Jackson 3**, with the package `tools.jackson` instead of `com.fasterxml.jackson`.
  - The converter `MappingJackson2HttpMessageConverter` is replaced by **`JacksonJsonHttpMessageConverter`**.

**Follow-ups:**

### Q: How do you customize JSON output, for example date format or ignoring nulls?
- Usually through **properties**, such as `spring.jackson.default-property-inclusion: non_null`, or **annotations** on the DTO like `@JsonIgnore` and `@JsonProperty`.
  - For more control, I define a **customizer bean** that adjusts Boot's auto-configured mapper, instead of replacing the whole converter.

---

### Q: Why does a String return value come back as text/plain and not JSON?
- **`StringHttpMessageConverter`** is earlier in the converter list than Jackson, and it handles `String`, so it **writes the text as-is**.
  - That's why returning `"hello"` gives plain text, while returning an object gives JSON.

## REST 10 — Request flow through DispatcherServlet

**Answer:**
- **`DispatcherServlet`** is Spring MVC's **front controller**: every HTTP request goes through this **one servlet**, which routes it to the right controller method.

- It asks a **`HandlerMapping`** which controller method matches the URL and HTTP method.
  - It then uses a **`HandlerAdapter`** to **call** that method, after resolving its arguments like `@PathVariable` and `@RequestBody`.

- The return value is written to the response by an **`HttpMessageConverter`**, such as Jackson for JSON.
  - If anything throws, a **`HandlerExceptionResolver`** turns the exception into an error response.

**Key points:**
- **The flow, step by step**:
  1. The request passes through the **servlet filters** (security, logging) and reaches the **`DispatcherServlet`**.
  2. **`HandlerMapping`** finds the matching method, such as `ProductController#get(Long)`, using the `@GetMapping` path and the HTTP method.
  3. **`HandlerInterceptor.preHandle`** runs, if any interceptors are registered.
  4. **`HandlerAdapter`** resolves the method's arguments, using **converters** for `@RequestBody`, and **invokes the method**.
  5. The return value is written as **JSON or XML** by an **`HttpMessageConverter`**, chosen through content negotiation.
  6. If an exception is thrown, **`HandlerExceptionResolver`** maps it to a status code, including `@ResponseStatus` and `@ExceptionHandler` methods.
  7. **`HandlerInterceptor.afterCompletion`** runs, and the response goes back through the filters.
```text
Client → Filters → DispatcherServlet → HandlerMapping → HandlerAdapter → Controller
                                                                            │
Client ← Filters ← HttpMessageConverter (JSON) ←──────── return value ──────┘
```

- **Key components**:

| Component | Job |
|---|---|
| **DispatcherServlet** | Front controller; coordinates everything |
| **HandlerMapping** | URL + method → which controller method |
| **HandlerAdapter** | Calls the method and resolves its arguments |
| **HttpMessageConverter** | Java object ↔ JSON/XML |
| **HandlerExceptionResolver** | Exception → error response |

- **REST vs server-rendered pages**:
  - With **`@RestController`**, the converter writes the body directly.
  - With a plain **`@Controller`** returning a view name, a **`ViewResolver`** finds a template instead, which is the step REST APIs skip.

- **Seeing it live**: setting `logging.level.org.springframework.web: DEBUG` logs every step, including the mapped method, the chosen media type, and the response status.

**Follow-ups:**

### Q: Who registers the DispatcherServlet in Spring Boot?
- Boot's **auto-configuration** creates it and maps it to **`/`**, so it receives every request.
  - Before Boot, it had to be declared manually in **`web.xml`** or a `WebApplicationInitializer`.

---

### Q: Where do filters and interceptors fit in this flow?
- **Filters** run **before** the `DispatcherServlet`, at the servlet level, so they see every request, including static files and errors.
  - **Interceptors** run **inside** Spring MVC, around the controller method, after the `HandlerMapping` has picked it (REST 12).

## REST 11 — Why DTOs instead of exposing entities

**Answer:**
- A **DTO** (Data Transfer Object) is a simple class, usually a **Java record**, that defines exactly **what the API sends and receives**.
  - It's kept separate from the **entity**, which is how data is stored in the database.

- Returning entities directly **leaks internal fields** (cost price, password hash, internal flags) and **ties the API to the database schema**, so renaming a column breaks clients.

- With DTOs, I control the **API contract**: the database model can change freely, clients only see **what they need**, and requests can only set the fields I **allow**.

**Key points:**
- **Response DTO hides internal fields**: the entity has everything, and the DTO exposes only the public part.
```java
public record Product(Long id, String name, BigDecimal price, BigDecimal costPrice) { }   // internal

public record ProductResponse(Long id, String name, BigDecimal price) {                  // API
    static ProductResponse from(Product p) {
        return new ProductResponse(p.id(), p.name(), p.price());
    }
}
```

- **Request DTOs prevent over-posting**:
  - If the controller accepted the entity in `@RequestBody`, a client could send `"costPrice": 0` or `"id": 5` and **overwrite fields** it should never touch.
  - A request DTO like `CreateProductRequest(name, price)` only **has the allowed fields**.

- **JPA-specific problems with exposing entities**: Jackson serializing **lazy-loaded** relations triggers **extra queries** or a `LazyInitializationException`, and **bidirectional** relations (Order ↔ OrderItem) cause **infinite recursion** in JSON.

- **Separate DTOs per use case**:
  - Create, update and response often need **different fields**.
  - For example, the client never sends an `id` on create, but always gets one back.
  - That's why ShopLite has `CreateProductRequest`, `UpdateProductRequest` and `ProductResponse`.

- **Mapping**:
  - For small apps, a **static `from()` method** on the record is enough.
  - Larger codebases often use **MapStruct**, which generates the mapping code at compile time.

**Follow-ups:**

### Q: Isn't writing DTOs and mappers just extra boilerplate?
- It's a small cost for a **stable, secure API**.
  - **Java records** make DTOs a single line each, and the mapping is usually a few lines.
  - For a tiny internal tool, returning entities can be acceptable, but for a public or long-lived API, DTOs are the standard.

---

### Q: Where should the mapping happen: controller or service?
- Both are common.
  - Many teams map in the **service**, so the service returns DTOs and the entity **never leaves the service layer**, which also avoids lazy-loading issues outside the transaction.
  - Others keep services entity-based and map in the **controller**.
  - What matters is that entities **never reach the JSON response**.

## REST 12 — Filter vs HandlerInterceptor vs AOP

**Answer:**
- A **Filter** is a **Servlet-level** component that runs **before the request reaches Spring MVC**.
  - It sees **every request**, including static files and requests rejected by security, and works with the raw request and response.

- A **HandlerInterceptor** runs **inside Spring MVC**, around the **controller method**, after Spring has picked which method will handle the request.
  - It **knows the handler**, meaning the controller class and method.

- **AOP** (an **`@Aspect`**) wraps **any Spring bean method**, such as services and repositories, not just web requests.
  - It knows nothing about HTTP but sees the **method arguments and return value**.

**Key points:**
- **Order of execution**:
```text
Request → Filter → DispatcherServlet → Interceptor.preHandle → [AOP] → Controller → Service [AOP]
Response ← Filter ← Interceptor.afterCompletion ←───────────────────────────────────────────┘
```

- **Comparison**:

| | Filter | Interceptor | AOP |
|---|---|---|---|
| Runs | Before Spring MVC | Around the controller | Around any bean method |
| Sees | Every request | Only controller requests | Only matching methods |
| Used for | Security, request ID | Per-endpoint checks, timing | Transactions, caching, auditing |

- **Filter**:
  - Extend **`OncePerRequestFilter`** so it runs exactly **once per request**, and register it as a `@Component`.
  - **Spring Security itself is a chain of filters**, which is why security rejects requests before any controller runs.
```java
@Component
class RequestIdFilter extends OncePerRequestFilter {
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) {
        MDC.put("requestId", UUID.randomUUID().toString());
        chain.doFilter(req, res);                      // continue to the next filter / Spring MVC
    }
}
```

- **Interceptor**:
  - Implement **`HandlerInterceptor`**, with **`preHandle`** before the controller (return `false` to stop the request), **`postHandle`** after it, and **`afterCompletion`** at the very end.
  - Register it with a **`WebMvcConfigurer`**, optionally for specific paths only.
```java
registry.addInterceptor(loggingInterceptor).addPathPatterns("/api/**");
```

- **Rule of thumb**:
  - If it's about **HTTP in general**, use a **Filter**.
  - If it needs to know **which controller method** runs, use an **Interceptor**.
  - If it's **business logic that cuts across services**, like transactions or auditing, use **AOP**.

**Follow-ups:**

### Q: Why is Spring Security built on filters and not interceptors?
- Security must protect **everything**: static files, error pages and even URLs with **no controller**.
  - Filters run **before** Spring MVC, so an unauthenticated request is **rejected early**, before any application code runs.

---

### Q: How do you control the order of multiple filters?
- With **`@Order`** on the filter class, or by registering it through a **`FilterRegistrationBean`** with `setOrder(...)`.
  - Lower numbers run first.
  - A request-ID filter should use **`Ordered.HIGHEST_PRECEDENCE`** so the ID exists even for requests that **security rejects**.

## REST 13 — @RestControllerAdvice + @ExceptionHandler returning ProblemDetail (RFC 9457)

**Answer:**
- **`@RestControllerAdvice`** is a class that handles exceptions for **all controllers in one place**.
  - Inside it, each **`@ExceptionHandler`** method catches a specific exception type and turns it into an HTTP error response.

- **`ProblemDetail`** is Spring's class for the standard error format **RFC 9457**.
  - Every error has the same JSON shape, with **`type`, `title`, `status`, `detail`** and **`instance`**, and the content type **`application/problem+json`**.

- Together they give clean code and consistent errors.
  - Controllers and services just **throw domain exceptions**, the advice maps them to the right status, and clients always get the **same error structure**.

**Key points:**
- **Handler example**: the domain exception carries no HTTP details, and the advice decides the status and body.
```java
@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(ProductNotFoundException.class)
    ProblemDetail handleNotFound(ProductNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Product not found");
        problem.setProperty("productId", ex.getProductId());      // custom extra field
        return problem;
    }
}
```

- **The response body**:
```json
{
  "type": "about:blank",
  "title": "Product not found",
  "status": 404,
  "detail": "Product 99 not found",
  "instance": "/api/products/99",
  "productId": 99
}
```

- **ProblemDetail fields**:
  - **`type`** is a URI identifying the error kind, defaulting to `about:blank`.
  - **`title`** is a short summary, **`status`** is the HTTP code, **`detail`** explains this occurrence, and **`instance`** is the request path.
  - **Custom properties** can be added with `setProperty`.

- **Spring's own errors as ProblemDetail**: setting **`spring.mvc.problemdetails.enabled: true`** makes built-in errors like 400 (wrong type), 405, 415 and 404 (no such URL) use the same format, so the whole API is consistent.

- **Catch-all for unexpected errors**:
  - An `@ExceptionHandler(Exception.class)` returns a generic **500** ProblemDetail and **logs the stack trace**.
  - The client never sees **internal details** like class names or SQL.

**Follow-ups:**

### Q: Does @RestControllerAdvice catch exceptions thrown in filters?
- No.
  - It only handles exceptions thrown **inside Spring MVC**, from controllers or anything they call.
  - Exceptions in **filters**, such as Spring Security rejecting a request, happen **before** the DispatcherServlet and are handled by the filter itself or Boot's error page.

---

### Q: What's the difference between @ExceptionHandler in a controller and in an advice?
- In a **controller**, it handles exceptions from **that controller only**.
  - In a **`@RestControllerAdvice`**, it applies **globally** to all controllers.
  - A controller-level handler **takes priority** when both match.

## REST 14 — @Valid / @Validated, custom validators, MethodArgumentNotValidException

**Answer:**
- I put **Bean Validation annotations** like `@NotBlank`, `@NotNull` and `@Positive` on the request DTO, and **`@Valid`** on the `@RequestBody` parameter.
  - Spring then **validates the input before the controller method runs**.

- If validation fails, Spring throws **`MethodArgumentNotValidException`**, and the client gets a **400 Bad Request**.
  - I handle it in my `@RestControllerAdvice` to return a **ProblemDetail** listing **each invalid field** and its message.

- When the built-in annotations aren't enough, I write a **custom constraint**: an annotation plus a class implementing **`ConstraintValidator`**.
  - **`@Validated`** is Spring's variant, used for **validation groups** and for validating method parameters on **service beans and configuration properties**.

**Key points:**
- **Constraints on the DTO, `@Valid` in the controller**:
```java
public record CreateProductRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull @Positive BigDecimal price) { }

@PostMapping
ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) { ... }
```

- **Common annotations**: **`@NotNull`** (not null), **`@NotBlank`** (not null and not just spaces, for Strings), **`@Size`**, **`@Min`/`@Max`**, **`@Positive`**, **`@Email`**, **`@Pattern`** (regex), and **`@Past`/`@Future`** for dates.

- **Returning field errors**:
  - By default the ProblemDetail only says "Invalid request content".
  - Overriding **`handleMethodArgumentNotValid`** in an advice that extends **`ResponseEntityExceptionHandler`** adds a clear **`errors`** map.
```json
{ "title": "Validation failed", "status": 400,
  "errors": { "name": "must not be blank", "price": "must be greater than 0" } }
```

- **Custom validator**:
  - An annotation marked with **`@Constraint`**, plus the validator class.
  - The validator is a Spring-managed object, so it can even **inject beans**.
```java
@Constraint(validatedBy = NoHtmlValidator.class)
public @interface NoHtml { String message() default "must not contain HTML"; ... }

public class NoHtmlValidator implements ConstraintValidator<NoHtml, String> {
    public boolean isValid(String value, ConstraintValidatorContext ctx) {
        return value == null || !value.matches(".*[<>].*");
    }
}
```

- **Validating path and query params**:
  - Since **Spring 6.1**, constraints directly on `@RequestParam` and `@PathVariable`, like `@PositiveOrZero BigDecimal maxPrice`, are validated **automatically**, with no `@Validated` on the controller.
  - A failure throws **`HandlerMethodValidationException`**, which is also a 400.
  - Older answers say the controller needs `@Validated`, which is **outdated** for controllers.

**Follow-ups:**

### Q: What's the difference between @Valid and @Validated?
- **`@Valid`** is the **standard Jakarta** annotation.
  - It triggers validation and also **cascades into nested objects**, such as a list of order items inside an order.

- **`@Validated`** is **Spring's** annotation.
  - It supports **validation groups**, for example different rules for create and update, and it enables method validation on **Spring beans**, like a service method with `@NotNull` parameters or a `@ConfigurationProperties` class.

---

### Q: Why validate in the API if the database also has constraints?
- API validation **fails fast** with a **clear 400 and field messages**, before any business logic runs.
  - A database constraint violation surfaces later as an **ugly 500** or a generic error, after work has already been done.
  - Both are useful, as two layers of protection.

## REST 15 — API versioning strategies; Spring Framework 7 built-in versioning

**Answer:**
- I version an API only for **breaking changes**, like removing or renaming a field or changing its type.
  - Adding a new optional field is **backward compatible**, so it doesn't need a new version.

- There are four common strategies: the **URL path** (`/api/v1/products`), a **request header** (`API-Version: 2`), a **query parameter** (`?version=2`), and a **media type parameter** (`Accept: application/json;version=2`).
  - The path is the most visible and easiest to test.
  - The header keeps URLs clean and stable.

- Since **Spring Framework 7** (Boot 4), versioning is **built in**.
  - You choose the strategy once in config, and then add a **`version`** attribute to the mapping, like `@GetMapping(path = "/{id}", version = "2")`.
  - Before Spring 7, people hand-rolled this with `/v1` path prefixes or `headers = "X-API-Version=2"` conditions.

**Key points:**
- **Configure once**:
  - Boot exposes `spring.mvc.apiversion.*` properties.
  - The **default** is used when the client sends no version, and versions used in mappings are **detected as supported** automatically.
```yaml
spring:
  mvc:
    apiversion:
      use:
        header: API-Version
      default: 1
```

- **Version per endpoint**:
  - Two methods share one URL, and Spring routes by version.
  - A mapping **without** `version` matches **every** version, so only the endpoints that changed need a v2.
```java
@GetMapping(path = "/{id}", version = "1")
public ProductResponse get(@PathVariable Long id) { ... }

@GetMapping(path = "/{id}", version = "2")
public ProductResponseV2 getV2(@PathVariable Long id) { ... }
```

- **Baseline versions**:
  - `version = "1.2+"` means "1.2 **and any later** version".
  - The endpoint then keeps working in new versions until a newer mapping replaces it.

- **Errors are automatic**:
  - An **unsupported** version, like `API-Version: 9`, gives **400** (`InvalidApiVersionException`).
  - A **missing** version, when it's required and there's no default, also gives **400** (`MissingApiVersionException`).
  - Both come back as a ProblemDetail.

- **Deprecation**:
  - An **`ApiVersionDeprecationHandler`** bean adds standard response headers (**`Deprecation`**, **`Sunset`**, **`Link`**) to calls on an old version.
  - Clients get a warning before the version is removed.
```java
@Bean
ApiVersionDeprecationHandler apiVersionDeprecationHandler() {
    var handler = new StandardApiVersionDeprecationHandler();
    handler.configureVersion("1").setSunsetDate(ZonedDateTime.parse("2027-06-30T00:00:00Z"));
    return handler;
}
```

**Follow-ups:**

### Q: Which strategy would you choose, and why?
- For a **public API**, I'd pick the **URL path**: it's obvious, cache-friendly, and easy to try in a browser.
  - For **internal services**, a **header** keeps resource URLs stable, so a product's URL doesn't change between versions.

- The most important thing is to pick **one strategy** and use it **consistently** across all services.

---

### Q: How do you retire an old version?
- First, **announce** it with `Deprecation` and `Sunset` headers and in the docs.
  - Then **monitor** traffic per version, for example with metrics tagged by version, and remove the old version only when usage drops to zero or the sunset date passes.

- Support at most **two versions** at a time.
  - Each extra version is code you still have to maintain and test.

## REST 16 — RestTemplate vs WebClient vs RestClient — which to use today; HTTP interface clients (@HttpExchange)

**Answer:**
- **RestTemplate** is the old **blocking** client with many `getForObject`/`exchange` overloads.
  - It's in **maintenance mode**: it still works, but gets no new features and is **planned for deprecation**, so new code shouldn't use it.

- **WebClient** is the **reactive, non-blocking** client from WebFlux.
  - I use it in **reactive apps**.
  - Pulling in WebFlux just to make HTTP calls from a normal MVC app is overkill.

- **RestClient** (Spring 6.1+) is the **modern blocking** client, with the same fluent style as WebClient but synchronous.
  - It's the **default choice for Spring MVC** apps today, especially with **virtual threads**.
  - On top of it, I define calls as an **`@HttpExchange` interface** and Spring generates the implementation, like Feign but built in.

**Key points:**
- **RestClient fluent API**:
  - You build a request, call `retrieve()`, and convert the body.
  - Error statuses (4xx/5xx) throw **`RestClientResponseException`** subclasses by default.
```java
ExchangeRates rates = restClient.get()
        .uri("/latest?base={base}&symbols={to}", "USD", "EUR")
        .retrieve()
        .body(ExchangeRates.class);
```

- **HTTP interface client**:
  - You declare an **interface** with **`@GetExchange`/`@PostExchange`**, using the same parameter annotations as controllers.
  - Spring creates a **proxy** that makes the real call, so there's no HTTP plumbing in business code.
```java
@HttpExchange(accept = "application/json")
public interface ExchangeRateClient {
    @GetExchange("/latest")
    ExchangeRates latest(@RequestParam String base, @RequestParam String symbols);
}
```

- **Boot 4 registers clients for you**:
  - **`@ImportHttpServices`** creates the proxy beans, and properties under **`spring.http.serviceclient.<group>`** set the base URL and timeouts.
  - Before Boot 4, you wired an `HttpServiceProxyFactory` by hand for each client.
```java
@Configuration
@ImportHttpServices(group = "exchange-rates", types = ExchangeRateClient.class)
class ExchangeRateConfig { }
```
```yaml
spring.http.serviceclient.exchange-rates:
  base-url: https://api.frankfurter.dev/v1
  connect-timeout: 2s
  read-timeout: 3s
```

- **Production concerns**:
  - Always set **timeouts**, because the default can wait forever and tie up threads.
  - Translate remote errors into **your own exceptions**: a bad input becomes a 400, and the other service being down becomes a **503**.
  - Inject the **auto-configured `RestClient.Builder`** so you get **tracing/metrics** for free.

**Follow-ups:**

### Q: Is RestTemplate deprecated?
- It's in **maintenance mode**: it gets bug fixes but no new features.
  - The Spring team has announced a **planned deprecation** in favor of RestClient, which exposes the same underlying infrastructure through a cleaner API.

- Existing RestTemplate code keeps working.
  - A RestClient can even be **created from an existing RestTemplate** (`RestClient.create(restTemplate)`) to migrate gradually.

---

### Q: Why use an @HttpExchange interface instead of RestClient directly?
- The interface is **declarative**: the call is defined in one place, it's **easy to read**, and it's easy to **mock in tests** because services depend on an interface.

- Use RestClient directly for **one-off or dynamic** calls, such as building the URL at runtime or streaming a response.

---

### Q: How is this different from OpenFeign?
- Spring Cloud **OpenFeign** does the same declarative job but is a **separate library**, and it's now in **maintenance mode**.
  - HTTP interfaces are **built into Spring Framework**, so they're the recommended choice for new code.
