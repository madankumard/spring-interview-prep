# Microservices — Notes

## MS 1 — Monolith vs modular monolith vs microservices; when NOT to use microservices

**Answer:**
- A **monolith** is one deployable application: all features run in one process and usually share one database.
  - It is simple to build, test, deploy and debug, but as it grows the code tends to get tangled, and the whole app must be released and scaled as one unit.

- A **modular monolith** is still one deployable, but the code is split into **modules with clear boundaries**, like `order`, `product` and `payment`.
  - Each module hides its internals and talks to others only through a small public API or through **events**, so you get most of the design benefits of microservices without the network.

- **Microservices** are small services that are **deployed, scaled and released independently**, and each one owns its own database.
  - They pay off when many teams work on the system or when parts need different scaling, but they bring network failures, distributed data and heavy operations work, so I would not start with them for a small team or a domain that is not well understood yet.

**Key points:**
- **Monolith strengths:**
  - Method calls are fast and never time out, one **ACID transaction** can cover several features, and there is one build, one deploy and one log to read.
  - **Weaknesses:** coupling grows over time (a "**big ball of mud**"), builds and startup get slow, one bug can take everything down, and you cannot scale or release one part alone.

- **The microservice premium:**
  - Every call between services goes over the network, so you need **timeouts, retries and circuit breakers**.
  - You also lose cross-service transactions and must use **sagas** and **eventual consistency**, and you need CI/CD per service, central logging, **distributed tracing** and service discovery.
  - The cost is real even when the system is small.

- A **modular monolith** organises code **by business module** (`order`, `product`, `payment`) instead of by technical layer (`controllers`, `services`, `repositories`).
  - Each module keeps its helper classes **package-private**, owns its own tables, and other modules use only its small **public API**, so no module reaches into another module's internals or tables.
```java
public class ProductService { ... }      // module API, used by other modules
class ProductPriceCalculator { ... }     // package-private, internal to the product module
```

- Modules should talk through **events** instead of direct calls, so the publisher does not know who listens.
  - This is **loose coupling**, and when a module later becomes its own service, the same event simply moves to a message broker.
  - Inside one Spring app, **`ApplicationEventPublisher`** with **`@TransactionalEventListener`** does this, and the listener runs only after the order's transaction commits.
```java
events.publishEvent(new OrderPaidEvent(order.getId(), order.getCustomerEmail(), order.getTotal()));

@TransactionalEventListener
void onOrderPaid(OrderPaidEvent event) { notificationService.send(event.customerEmail(), "Order paid"); }
```

- **When NOT to use microservices:**
  - A **small team** (one team can own one app; **Conway's law** says your architecture mirrors your team structure), an **early product** whose boundaries are still changing (a wrong split is very expensive to undo), no mature **CI/CD and monitoring**, or features that need **strong consistency** together.
  - The common advice is **"monolith first"**: start modular and extract a service only for a concrete reason, such as independent scaling, a different release cadence or fault isolation.

- A clean modular monolith is the **best starting point for microservices**, because each module boundary becomes a service boundary.
  - Modules that already talk through events and own their own tables can be extracted with little change.

**Follow-ups:**

### Q: What is a distributed monolith, and why is it bad?
- A **distributed monolith** is a set of services that look separate but still have to be **changed and deployed together**, for example because they share one database, share domain classes in a common library, or call each other in long synchronous chains.

- It is the worst of both worlds: you pay all the costs of microservices (network failures, latency, many deployments) but get none of the benefits, because no service can be released or scaled on its own.

- The usual causes are splitting by technical layer instead of by business capability, and skipping clear boundaries before splitting.
  - That is why boundaries should be proven inside a modular monolith first.

---

### Q: Can't a monolith scale too?
- Yes.
  - A monolith can **scale horizontally** by running several identical instances behind a **load balancer**, as long as it is **stateless** (no in-memory sessions, or sessions stored in Redis or the database).

- The limit is that you must scale **everything together**.
  - If only the product search is busy, you still have to start full copies of the whole app, including payment and admin code, which wastes memory and CPU.

- Microservices let you scale only the hot part, for example ten instances of `product-service` and two of `order-service`.
  - Most systems never reach a load where this matters, which is another reason to start with a monolith.

---

### Q: What signals tell you it's time to move from a monolith to microservices?
- **Team friction:**
  - Many teams work in one codebase and keep blocking each other with merge conflicts, a shared release train and long regression testing.
  - Splitting by business capability lets each team own and release its service alone.

- **Uneven load:**
  - One part, like product search or checkout during a sale, needs far more instances than the rest.
  - With a separate service you scale only that part instead of the whole app.

- **Different release speed or risk:**
  - One area changes daily while another, like payments, must change rarely and carefully.
  - A separate service also gives **fault isolation**, so a crash in reporting does not take checkout down.

- If none of these hurt today, the honest answer is to stay a well-structured monolith, because "everyone uses microservices" is not a reason.

## MS 2 — How to split a monolith into services — by business capability, DDD bounded contexts; migrating step by step with Strangler Fig

**Answer:**
- I split services by **what the business does**, not by technical layers.
  - For a shop that means a **product service**, an **order service**, an **inventory service** and a **payment service**, and each one owns its own code and its own data.

- To find where one service ends and the next begins, I look at **words that change meaning**.
  - "Product" means name and price to the catalog team, but quantity and warehouse to the inventory team, and DDD calls each of those areas a **bounded context**.
  - Each bounded context is a good candidate for one service.

- I don't rewrite the monolith in one go.
  - I use the **Strangler Fig pattern**: put a **gateway** in front, move **one small feature at a time** into a new service, send that feature's traffic to the new service, and delete the old code, until the monolith is gone.

**Key points:**
- **Split by business, not by layer:**
  - If you make a "controller service", a "service-layer service" and a "database service", every feature needs all three, so they must always change together and nothing is gained.
  - It's like splitting a restaurant into **kitchen, billing and delivery**, not into "people with knives" and "people with plates".

- **Bounded context in simple words:**
  - It is an area of the business where every word has **one clear meaning**.
  - Instead of one huge `Product` class shared by everyone, each service keeps a **small model with only the fields it needs**, and the services share only the **product ID**.
```java
// product-service
record Product(Long id, String name, BigDecimal price) {}
// inventory-service
record StockItem(Long productId, int quantity, String warehouse) {}
```

- **Keep things that change together in one service:**
  - An order and its order items are always saved together, so they belong in the same service.
  - If two services always have to change together, they are probably **one service** split by mistake.

- **Strangler Fig in simple words:**
  - The name comes from a vine that grows around an old tree and slowly replaces it.
  - For ShopLite: put a gateway in front, build **reviews** as a new `reviews-service`, point `/reviews` requests to it, and remove reviews from ShopLite.
  - Everything else still goes to the monolith.
```yaml
spring:
  cloud:
    gateway:
      server:
        webmvc:
          routes:
            - id: reviews-service              # the moved feature
              uri: http://reviews-service:8081
              predicates:
                - Path=/api/products/*/reviews/**
            - id: monolith                     # everything else, kept last
              uri: http://shoplite:8080
              predicates:
                - Path=/**
```

- **Start with an easy feature:**
  - Pick something small with few links to the rest, like **reviews** or **notifications**, not the core order flow.
  - That way the first move teaches the team the process with little risk.

**Follow-ups:**

### Q: How do you know you split the services wrong?
- If one small feature **always needs changes in two services**, or two services **call each other all the time** for every request, the line is in the wrong place.

- The fix is usually to **merge** them, or to move the logic into the service that owns the data.
  - It is safer to start with **fewer, bigger services** and split later.

---

### Q: Why not rewrite the whole monolith from scratch?
- A full rewrite takes months, new features stop, and everything goes live on **one risky day**.
  - Many such rewrites fail or get cancelled.

- With Strangler Fig, every step is **small**, the old app keeps running, and if a new service has problems, you just **switch the route back** to the monolith.

---

### Q: What is the hardest part of moving a feature out?
- The **data**.
  - In the monolith, all tables are in one database, and the new service needs **its own tables**.

- You copy the data to the new service's database, keep it in sync for a short time, and then make the monolith stop using those tables.
  - The new service must **not keep reading the monolith's database**, because that ties them together again.

## MS 3 — Database per service — why, and the problems it creates

**Answer:**
- **Database per service** means each service owns its own data, and **no other service may read or write its tables directly**.
  - If order-service needs stock data, it asks inventory-service through its API or listens to its events.

- The reason is **independence**.
  - A service can change its tables, pick its own database type and be deployed or scaled alone, without breaking other services, like each shop in a mall keeping its own stock room and accounts.

- The price is that the data is now spread out.
  - You lose **joins across services** and **one transaction across services**, so you need API calls or copied data for queries, and patterns like **Saga** and **eventual consistency** to keep data correct.

**Key points:**
- **Why a shared database is a trap:**
  - If order-service and inventory-service both use the `products` table, renaming one column breaks both services, and they must be deployed together.
  - That turns them into a **distributed monolith**: many services on paper, but one tightly coupled system in practice.

- **"Own database" does not always mean a separate server:**
  - It can be a separate **schema** or set of tables on the same PostgreSQL server, as long as each service has its **own login** and can't touch other services' tables.
  - Separate servers give better isolation, but cost more to run.
```yaml
# order-service
spring:
  datasource:
    url: jdbc:postgresql://db:5432/shoplite?currentSchema=orders
    username: order_service       # this user has rights only on the orders schema
```

- **Problem 1, no joins:**
  - "show order with product names" was one SQL join in the monolith.
  - Now order-service must **call product-service** for the names (API composition), or **keep a local copy** of the product name, updated from product events.
```java
record OrderItem(Long productId, String productName, BigDecimal price, int quantity) {}   // name copied at order time
```

- **Problem 2, no single transaction:**
  - Placing an order and reducing stock used to be one `@Transactional` method.
  - Now they are in two databases, so if the stock update fails, the order must be **undone with a compensating step**.
  - This is the **Saga** pattern (MS 6).

- **Problem 3, data is briefly out of sync:**
  - A copied product name or stock count may be a few seconds old, which is **eventual consistency** (MS 8).
  - You also have more databases to back up, monitor and migrate, and reports that need data from many services usually get a separate **reporting database** fed by events.

**Follow-ups:**

### Q: Can two services share one database if they are closely related?
- It is allowed for a short time, for example **during a migration** from the monolith, but it should not stay that way.
  - Shared tables couple the services again, so a change in one breaks the other.

- If two services really need the same tables all the time, that is a sign they should be **one service**.

---

### Q: How do you build a report that needs data from several services?
- For a few records, the caller can **call each service's API** and combine the results, which is called **API composition**.
  - This is slow and fragile for big reports.

- For real reporting, each service **publishes events**, and a separate reporting or search store (like a data warehouse or Elasticsearch) builds its own combined copy.
  - This is the idea behind **CQRS** (MS 9).

---

### Q: How do you copy data from another service and keep it fresh?
- The owning service **publishes an event** when its data changes, like `ProductRenamed`, and the other service **updates its local copy** when it receives it.

- Only copy the few fields you need, and accept that the copy can be a few seconds behind.
  - The owning service is always the **single source of truth**.

## MS 4 — Sync (REST) vs async (messaging) communication

**Answer:**
- In **synchronous** communication, one service calls another (usually over **REST**) and **waits for the answer** before it continues.
  - It's like a phone call: simple and immediate, but both sides must be available at the same time.

- In **asynchronous** communication, a service **sends a message or event to a broker** (like Kafka or RabbitMQ) and carries on without waiting, and other services process it later.
  - It's like sending a text message: the receiver can be busy or down, and it reads the message when it's back.

- I use **sync when the caller needs the answer right now**, like checking a price or stock before confirming an order.
  - I use **async when something just needs to happen eventually**, like sending an email or updating a report after an order is paid, because it keeps services loosely coupled and more resilient.

**Key points:**
- **Sync (REST) in Spring:**
  - An **HTTP interface client** (`@HttpExchange`) or `RestClient` calls the other service and gets the response back in the same request.
  - ShopLite already does this when `ExchangeRateClient` calls the exchange-rate API.
```java
@HttpExchange("/api/inventory")
interface InventoryClient {
    @GetExchange("/{sku}")
    StockResponse stock(@PathVariable String sku);   // caller waits for this answer
}
```

- **The cost of sync:**
  - If inventory-service is slow or down, order-service is slow or fails too, which is **temporal coupling** (both must be up at the same moment).
  - Long chains like A → B → C → D multiply the delay and the failure risk, so every sync call needs a **timeout**, and usually **retry** and a **circuit breaker** (MS 10).

- **Async (messaging):**
  - The publisher sends an **event** that describes something that already happened, like `OrderPaid`, and does not know who listens.
  - Any number of services can react, the broker keeps the message if a consumer is down, and new consumers can be added without changing the publisher.
```java
events.publishEvent(new OrderPaidEvent(order.getId(), order.getCustomerEmail(), order.getTotal()));
// in microservices the same event goes to a broker, and notification-service consumes it
```

- **The cost of async:**
  - The result is not immediate, so data is **eventually consistent** (MS 8).
  - The flow is harder to follow and debug, you need a broker to run, and consumers must handle **duplicate messages** safely (idempotent consumers).

- **Most systems mix both:** for example, placing an order calls inventory **synchronously** to check stock, so the user gets an immediate answer, and then publishes `OrderPlaced` **asynchronously** for emails, loyalty points and reports.

**Follow-ups:**

### Q: What is the difference between a command and an event?
- A **command** asks one specific service to do something, like `ReserveStock`, and the sender expects it to be done.
  - An **event** announces that something **already happened**, like `OrderPlaced`, and the sender does not care who reacts.

- Events give looser coupling, because the publisher never needs to know its listeners.
  - Commands make sense when exactly one service must perform an action.

---

### Q: Is async always better because it is more resilient?
- No.
  - If the user needs the result **in the same response**, like "is this item in stock?", async makes the flow complicated, because you would need polling or callbacks to get the answer back.

- Async also adds a broker, eventual consistency and harder debugging.
  - A good rule is **sync for queries that need an answer now**, and **async for side effects** that can happen a little later.

---

### Q: What other ways are there for services to talk besides REST?
- **gRPC** is a fast, binary protocol over HTTP/2 with strict contracts from `.proto` files, and it is popular for internal service-to-service calls.
  - **GraphQL** lets a client ask for exactly the fields it needs, and is mostly used between the frontend and a gateway.

- For async, the common choices are **Kafka** (an event log that keeps messages and can replay them, built for high volume) and **RabbitMQ** (a classic message queue with flexible routing).

## MS 5 — Why avoid distributed transactions / 2PC

**Answer:**
- A **distributed transaction** is one transaction that spans **several databases or services**, so either all of them commit or all of them roll back.
  - The classic way to do it is **two-phase commit (2PC)**, where a **coordinator** first asks everyone "can you commit?" and only then tells everyone "commit".

- In microservices we avoid it because it **locks data in every service until the slowest one answers**, it makes all services depend on the coordinator and on each other being up, and most modern tools (REST APIs, Kafka, many cloud databases) **don't support it at all**.

- Instead, each service does a **normal local transaction** in its own database, and the services are kept in line with the **Saga** pattern (with compensating steps) and the **Transactional Outbox** for reliable events.
  - We accept **eventual consistency** in exchange for independence and availability.

**Key points:**
- **How 2PC works, simply:**
  - In **phase 1 (prepare)**, the coordinator asks the order database and the inventory database to get ready, and each one locks its rows and answers "yes" or "no".
  - In **phase 2 (commit)**, if everyone said yes, the coordinator tells all of them to commit; if anyone said no, it tells all of them to roll back.

- **Problem 1, locks and slowness:**
  - Between prepare and commit, every participant **holds its locks**.
  - If one service or the network is slow, rows in all the other databases stay locked, and other requests have to wait.

- **Problem 2, the coordinator is a single point of failure:**
  - If the coordinator crashes after "prepare" but before "commit", the participants are stuck **in doubt**.
  - They can't commit or roll back on their own, so their locks can stay held until the coordinator comes back.

- **Problem 3, availability and coupling:**
  - A 2PC transaction succeeds only if **every** participant is up at that moment, so more services means more failed transactions.
  - It also ties services together in exactly the way microservices try to avoid, and REST calls and message brokers like Kafka can't take part in a 2PC anyway.

- **What to do instead:**
  - Keep each `@Transactional` **inside one service**, and connect the steps with events.
  - If a later step fails, run a **compensating action** to undo the earlier one, for example cancel the order if the stock can't be reserved.
  - That is the Saga (MS 6), and the Outbox (MS 7) makes sure the event is never lost.
```java
@Transactional                       // local transaction, order database only
public Order placeOrder(PlaceOrderRequest request) {
    Order order = orderRepository.save(Order.pending(request));
    events.publishEvent(new OrderPlacedEvent(order.getId()));   // inventory reacts later in its own transaction
    return order;
}
```

**Follow-ups:**

### Q: Does Spring support distributed transactions?
- Yes, through **JTA** (Jakarta Transactions) with an external transaction manager such as **Atomikos** or **Narayana**, which can run 2PC across two databases or a database and a JMS broker.
  - Spring Boot no longer auto-configures Atomikos out of the box.

- It can make sense inside **one application** that writes to two resources, like a legacy system.
  - Between microservices it is almost never used, because of the locking and coupling problems.

---

### Q: Isn't eventual consistency risky for things like money or stock?
- It is fine as long as the system **always reaches a correct final state**, and the business decides how to handle the short window.
  - For example, an order stays `PENDING` until stock is reserved and payment succeeds, and the user sees "processing" instead of "confirmed".

- Within one service, you still use normal ACID transactions.
  - For example, payment-service updates the balance and records the payment in **one local transaction**, so money is never half-moved inside that service.

---

### Q: What is 3PC, and does it fix 2PC?
- **Three-phase commit** adds an extra "pre-commit" step so participants can make progress if the coordinator crashes.
  - It still fails under network splits, and it is even slower, so it is rarely used in practice.

- In interviews, the expected answer is: avoid distributed commit protocols between microservices, and use **Saga + Outbox + idempotent consumers** instead.

## MS 6 — Saga — choreography vs orchestration

**Answer:**
- A **Saga** is a way to run one business process across several services **without a distributed transaction**.
  - The process is split into **steps**, each step is a **local transaction** in one service, and if a later step fails, the earlier steps are undone with **compensating actions**.

- In **choreography**, there is no central boss.
  - Each service **listens for events** and reacts by doing its step and publishing the next event, like dancers who each know their own moves.

- In **orchestration**, one **orchestrator** service tells each service what to do, step by step, and decides what to undo when something fails, like a conductor leading an orchestra.
  - I pick choreography for **short, simple flows**, and orchestration when the flow has **many steps or complex rules**.

**Key points:**
- **The ShopLite order Saga:**
  - (1) order-service creates the order as `PENDING`, (2) payment-service charges the card, (3) inventory-service reserves stock, (4) order-service marks the order `CONFIRMED`.
  - If stock can't be reserved at step 3, the earlier steps are undone: payment-service **refunds** the card and order-service marks the order `CANCELLED`.

- **Compensating action:**
  - This is a new local transaction that **undoes the business effect** of an earlier step.
  - It is not a database rollback, because that step was already committed.
  - Not everything can be undone: an email that was already sent can only be followed by a "sorry, your order was cancelled" email, so put such steps **at the end** of the Saga.
```java
@Transactional
public void refund(Long orderId) {                        // compensation for "charge card"
    Payment payment = paymentRepository.findByOrderId(orderId).orElseThrow();
    payment.markRefunded();
    gateway.refund(payment.getTransactionId());
}
```

- **Choreography in practice:**
  - Each service listens to the previous event and publishes its own.
  - It is **loosely coupled** and needs no extra component, but the whole flow is spread across services, so it is **hard to see and debug**, and cyclic event chains are easy to create once there are many steps.
```java
// payment-service
@KafkaListener(topics = "order-placed")
void onOrderPlaced(OrderPlacedEvent event) {
    paymentService.charge(event.orderId(), event.total());
    kafka.send("payment-completed", new PaymentCompletedEvent(event.orderId()));
}
```

- **Orchestration in practice:**
  - An orchestrator, usually inside order-service, keeps the **Saga state** in its database (which step it is on) and sends commands like `ChargePayment` and `ReserveStock`.
  - The whole flow is in **one place**, so it is easy to read, change and monitor, but the orchestrator is extra logic, and it must not turn into a "god service" that holds everyone's business rules.
```java
// order-service orchestrator
void onPaymentCompleted(Long orderId) { saga.step(orderId, RESERVE_STOCK); inventory.send(new ReserveStock(orderId)); }
void onStockFailed(Long orderId)      { saga.step(orderId, COMPENSATING);  payment.send(new RefundPayment(orderId)); }
```

- **What every Saga needs:**
  - Each step must publish its event **reliably**, using the Transactional Outbox (MS 7).
  - Each consumer must be **idempotent**, because messages can arrive twice (MS 8).
  - And the order needs clear states, like `PENDING`, `CONFIRMED` and `CANCELLED`, so users and support can see where the process is.

**Follow-ups:**

### Q: How does a Saga differ from a normal ACID transaction?
- An ACID transaction is **all or nothing at once**: other users never see half-done work.
  - A Saga commits each step separately, so for a short time others can see **in-between states**, like an order that is paid but not yet confirmed.

- So a Saga gives **eventual consistency**, not isolation.
  - You handle this with clear statuses and by making sure the final state is always correct.

---

### Q: What happens if a compensating action fails?
- Compensations must be designed to **eventually succeed**: they are **retried** until they work, and they must be **idempotent**, so running a refund twice does not refund twice.

- If it still fails after many retries, the Saga is marked as failed and an **alert** goes out, so a person can fix it by hand.
  - That is why Saga state and logs must be easy to find.

---

### Q: When would you choose choreography, and when orchestration?
- **Choreography** fits when there are only **2–4 steps** and each service just reacts to one event.
  - It is simple and keeps services independent.

- **Orchestration** fits when there are **many steps, branches, timeouts or complex compensations**, because the whole flow lives in one place.
  - Workflow engines such as **Temporal** or **Camunda** are often used for this in bigger systems.

---

### Q: Why does the orchestrator choose the reservation ID, not product-service?
- If product-service generated the ID and its response got lost in a **timeout**, order-service would never learn which reservation to release.
  - When the **caller picks the ID** (a UUID) before the call, it can always name that reservation later.

- The same ID becomes the **idempotency key** later: a retried reserve with the same ID can be recognized as a duplicate instead of reserving twice.

---

### Q: Why isn't the whole Saga one @Transactional method?
- A transaction around the whole flow would hold a **database connection and row locks** while waiting for product-service and the payment gateway.
  - And it still couldn't undo product-service's commit: a local rollback only hides the order, while the stock stays reserved.

- So the orchestrator itself has **no transaction**, and each step is a **short local transaction** of its own, like "save the order as PLACED" or "mark it CANCELLED".

---

### Q: Why keep a declined order as CANCELLED instead of rolling it back?
- The order row **is the Saga's state**: it records which reservation it holds and how the process ended.
  - After a rollback there's no trace of the attempt, so nothing could finish or check the compensation later.

- Support and the customer can also see what happened, and the recorded payment attempt points to an order that really exists.

---

### Q: What does the compensation look like, and what if it fails?
- It is a **semantic undo**: releasing the reservation adds the stock back and marks the reservation `RELEASED`.
  - Releasing it a second time changes nothing, so stock is never given back twice.

- If product-service is down at that moment, a direct call just fails and the stock **leaks**.
  - That's why compensations are sent through the **Transactional Outbox** (MS 7) and retried until they succeed.

## MS 7 — Transactional Outbox

**Answer:**
- The **Transactional Outbox** solves the **dual-write problem**: a service must save data in its database **and** publish an event to a broker, and these are two different systems, so one can succeed while the other fails.
  - Then the order is saved but nobody hears about it, or the event goes out for an order that was rolled back.

- The fix is to **not publish directly**.
  - In the **same local transaction** that saves the order, the service also inserts the event into an **`outbox` table** in its own database, so both are saved together or not at all.

- A separate **relay** then reads new rows from the outbox table, **publishes them to the broker** and marks them as sent.
  - If the broker is down, the rows simply wait and are sent later, so **no event is ever lost**.

**Key points:**
- **The dual-write problem in ShopLite:**
  - `placeOrder()` saves the order and then calls `kafka.send("order-placed", ...)`.
  - If the app crashes between the two, the order exists but payment-service never hears about it.
  - If you send first and the database commit then fails, payment-service charges a card for an order that doesn't exist.

- **Writing to the outbox:**
  - The order row and the outbox row are written in **one `@Transactional` method**, in the same database.
  - The database guarantees both are committed together, which is the whole trick.
```java
@Transactional
public Order placeOrder(PlaceOrderRequest request) {
    Order order = orderRepository.save(Order.pending(request));
    outboxRepository.save(OutboxEvent.of("order-placed", order.getId(), toJson(new OrderPlacedEvent(order.getId()))));
    return order;                                   // no direct call to the broker here
}
```

- **The outbox table:**
  - It holds what to send and whether it was sent.
  - Typical columns are an **event ID**, the **topic** or event type, the **aggregate ID** (like the order ID, used as the message key so events for one order stay in order), the **JSON payload**, the creation time, and a sent flag or sent time.
```sql
CREATE TABLE outbox_events (
    id           UUID PRIMARY KEY,
    topic        VARCHAR(100) NOT NULL,
    aggregate_id VARCHAR(100) NOT NULL,
    payload      JSONB        NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    sent_at      TIMESTAMPTZ
);
```

- **Relay option 1, polling:**
  - A `@Scheduled` job reads unsent rows in batches, publishes them, and sets `sent_at`.
  - It is easy to build.
  - When several instances run, use **`SELECT ... FOR UPDATE SKIP LOCKED`** so two instances don't send the same row.
```java
@Scheduled(fixedDelay = 1000)
@Transactional
public void relay() {
    for (OutboxEvent e : outboxRepository.findUnsentBatch(100)) {      // FOR UPDATE SKIP LOCKED
        kafka.send(e.getTopic(), e.getAggregateId(), e.getPayload()).join();
        e.markSent();
    }
}
```

- **Relay option 2, change data capture (CDC):**
  - A tool such as **Debezium** reads the database's **transaction log** (PostgreSQL's WAL) and turns every new outbox row into a message.
  - There is no polling delay or extra load from queries, but there is one more piece of infrastructure to run.

- **At-least-once, so consumers must be idempotent:**
  - If the relay sends a message and crashes **before** marking the row as sent, it sends the same message again after restart.
  - So the outbox guarantees **at least once** delivery, and every consumer must safely ignore duplicates, using the **event ID** (MS 8).

**Follow-ups:**

### Q: Why not just publish the event after the transaction commits?
- Publishing in `@TransactionalEventListener(phase = AFTER_COMMIT)` avoids sending events for rolled-back orders.
  - But if the app **crashes** or the broker is down right after the commit, the event is **lost forever**, because it existed only in memory.

- The outbox stores the event **in the database**, so it survives crashes and broker outages and is sent once things recover.

---

### Q: How do you stop the outbox table from growing forever?
- Delete or archive rows once they are sent, for example with a nightly job that removes rows where `sent_at` is older than a few days.

- Keeping sent rows for a short time is useful for **debugging and re-sending** events, but the table should stay small, so the relay's query for unsent rows stays fast.

---

### Q: What is the Inbox pattern?
- It is the **consumer-side** partner of the outbox.
  - When a message arrives, the consumer stores its **event ID** in an `inbox` (or `processed_messages`) table **in the same transaction** as its own work.

- If the same message arrives again, the event ID is already there, so the consumer **skips it**.
  - This makes the consumer idempotent and gives effectively **exactly-once processing** on top of at-least-once delivery.

---

### Q: Can the outbox be used without a message broker?
- Yes.
  - The outbox row doesn't have to become a Kafka message: it can be a **command for another service**, and the relay sends it as a **REST call**.
  - In ShopLite, "mark the order CANCELLED" and "release the stock in product-service" are the dual write, so the cancel and a `STOCK_RELEASE_REQUESTED` row commit in **one transaction**.

- The guarantees stay the same: the request survives a crash or an outage of product-service, and it is delivered **at least once**, so the receiver must be idempotent.

---

### Q: What does the relay do when the other service is down for a long time?
- Each failed send increases an **attempts** counter, stores the **last error**, and moves **next attempt** forward with **exponential backoff** (2s, 4s, 8s … up to a cap).
  - The row is never dropped, and a long outage costs one call per minute instead of one per relay run.

- After a number of attempts the relay logs at **error level** (or raises an alert), so a person notices a request that will never succeed, like one for data that no longer exists.

---

### Q: Whose token does the relay send?
- The relay runs on a **scheduler thread**, long after the customer's request has ended, so there is no user token to relay.
  - It logs in as the **service itself** (a machine account) and caches that token until shortly before it expires.

- The service account gets only the permission it needs, like `stock:release`, so a customer token can't release stock and the service token can't do anything else.
  - With a standard OAuth2 server, this is the **client credentials** grant.

## MS 8 — Eventual consistency, CAP theorem, idempotent consumers

**Answer:**
- **Eventual consistency** means that after a change, different services may show **different data for a short time**, but if no new changes come in, they all **end up with the same correct data**.
  - For example, an order is paid in order-service, and a second later inventory-service has reserved the stock.

- The **CAP theorem** says that when the network between parts of a system breaks (a **partition**), a distributed system must choose between **consistency** (everyone sees the latest data, or gets an error) and **availability** (everyone gets an answer, even if it may be old).
  - Microservices usually choose **availability**, and accept eventual consistency.

- Because messages are delivered **at least once**, the same event can arrive twice.
  - An **idempotent consumer** gives the same result whether it handles a message once or five times, usually by **remembering the IDs of messages it has already processed** and skipping duplicates.

**Key points:**
- **Eventual consistency in ShopLite:**
  - After `OrderPaidEvent`, the order is `PAID` straight away, but the email and the stock reservation happen a moment later in other services.
  - The UI handles this with clear statuses like **"Processing"**, instead of pretending everything is done instantly.

- **CAP in simple words:**
  - **C** (Consistency) means every read gets the latest write, **A** (Availability) means every request gets a non-error answer, and **P** (Partition tolerance) means the system keeps working when the network splits.
  - In a distributed system, network problems **will** happen, so P is a must, and the real choice is **C or A during a failure**.
  - A bank balance check may choose C (refuse to answer), and a product catalog chooses A (show a slightly old price).

- **Why duplicates happen:**
  - A consumer processes a message and crashes **before** telling the broker "done", so the broker delivers it again.
  - The outbox relay can also send the same event twice (MS 7).
  - So brokers promise **at-least-once** delivery, and the consumer must make it safe.

- **Idempotent consumer with a processed-messages table:**
  - The consumer saves the **event ID** in the same transaction as its own work, and a **unique key** on that column rejects a second insert.
  - If the ID is already there, the message is skipped.
```java
@Transactional
public void onOrderPaid(OrderPaidEvent event) {
    if (processedMessages.existsById(event.eventId())) {
        return;                                               // duplicate, already handled
    }
    inventoryService.reserve(event.orderId());
    processedMessages.save(new ProcessedMessage(event.eventId(), Instant.now()));   // same transaction
}
```

- **Naturally idempotent operations:**
  - Some changes are safe to repeat on their own.
  - "**Set** order status to `PAID`" gives the same result twice, but "**add** 10 loyalty points" does not, so prefer **setting a state** over **adding a delta**, or guard the delta with the event ID.

**Follow-ups:**

### Q: What is the difference between at-most-once, at-least-once and exactly-once delivery?
- **At-most-once:**
  - A message is never repeated but **can be lost**, which is fine for things like metrics.
  - **At-least-once:** a message is **never lost** but **can repeat**, which is the normal choice for business events.

- **Exactly-once** end to end is very hard across different systems.
  - In practice we get **effectively exactly-once** by combining at-least-once delivery with **idempotent consumers**.

---

### Q: What is the difference between an idempotent consumer and an idempotent REST API?
- They solve the same problem in different places.
  - An **idempotent REST API** uses an **`Idempotency-Key` header** sent by the client, so a retried `POST /orders` doesn't create two orders (REST 4).

- An **idempotent consumer** uses the **event ID** from the message, so a redelivered `OrderPaid` event doesn't reserve stock twice.
  - Both store the key and return or skip the earlier result.

---

### Q: Is CAP about normal operation too?
- No.
  - CAP only describes what happens **during a network partition**.
  - When everything works, a system can be both consistent and available.

- The extension **PACELC** adds this: if there is a Partition, choose A or C; **Else**, choose between **Latency** and **Consistency**, because waiting for all copies to agree makes every request slower.

---

### Q: How do you make a REST command idempotent without a processed-messages table?
- Let the **caller choose the ID** of the thing it creates and send it in the request.
  - In ShopLite, order-service picks the **reservation ID** (a UUID) before it calls `POST /api/products/reservations`, and sends the same ID again on every retry.

- The receiver's own row is then the record of "already done": product-service first looks up the reservation by that ID, and if it exists it **returns the first result again** and takes no stock.
  - The **primary key** on `stock_reservations.id` is the hard guarantee behind that check.

---

### Q: What happens when the retry arrives while the first call is still running?
- Both calls look up the ID, both find nothing, and both try to insert it.
  - The **unique primary key** lets only the first insert commit, so the second one fails with a **duplicate key** error, and its whole transaction rolls back, **stock change included**.

- product-service then runs the call once more, finds the committed reservation, and returns it.
  - The caller just sees a normal answer, and the stock was taken exactly once.

---

### Q: What if the same key comes back with a different request?
- Then it is not a retry but a **reused key**, usually a bug in the caller.
  - Returning the old result would hide that bug, and doing the new work would break the "one key, one effect" promise.

- So the receiver compares the request with what it stored and answers **409 Conflict** when they differ.
  - ShopLite does the same when a reservation that was already **released** is requested again.

---

### Q: Why does an idempotent receiver let the caller retry more?
- Without it, a **read timeout** is unsafe to retry: the first call may have committed, and a second one would reserve the stock twice.
  - So order-service used to retry only when the **connection failed**, which means the request never arrived.

- With an idempotent reserve, a retry after a timeout or a **5xx** just returns the first result.
  - Only an **open circuit** is still not retried, because the breaker rejects the call without trying.

## MS 9 — CQRS and event sourcing basics

**Answer:**
- **CQRS (Command Query Responsibility Segregation)** means using **one model for writing** data (commands, like "place order") and **a separate model for reading** it (queries, like "show my orders").
  - Each side can then be shaped and scaled for its own job.

- **Event sourcing** means you don't store only the **current state** of something; you store **every change as an event**, like `OrderPlaced`, `OrderPaid` and `OrderShipped`.
  - The current state is rebuilt by **replaying the events**, much like a bank account balance is the sum of all its transactions.

- They are often used together, but each one can be used alone.
  - Both add real complexity, so I use them only where they clearly pay off, for example **heavy or complex reads across services** (CQRS) or a **full audit history** (event sourcing), not for normal CRUD.

**Key points:**
- **Why split reads and writes:**
  - The write side needs rules and validation (an order can't be paid twice), while the read side needs **fast, ready-made views**, often joining data from many services.
  - One model that serves both ends up good at neither.
  - Reads are also usually far more frequent, so the read side can be **scaled separately**.

- **CQRS across microservices:**
  - The write side saves the change and publishes an event, and a **read-model updater** listens and stores a **denormalized view** (one row with everything the screen needs), for example in its own table, Elasticsearch or Redis.
  - This also solves the "no joins across services" problem from MS 3.
```java
@KafkaListener(topics = "order-paid")
void on(OrderPaidEvent event) {
    orderViewRepository.save(new OrderView(event.orderId(), event.customerName(),
            event.productNames(), event.total(), "PAID"));   // ready-to-read row for "my orders"
}
```

- **The cost of CQRS:**
  - The read model is updated after the write, so it is **eventually consistent**.
  - A user may place an order and not see it in "my orders" for a moment, which the UI must handle.
  - There is also more code and more storage to keep in sync.

- **Event sourcing in simple words:**
  - The **event store** is an append-only list of events, and you never update or delete them.
  - To get the current order, you load its events and **apply them in order**.
  - For aggregates with many events, you save a **snapshot** now and then, so you only replay the events after it.
```java
Order order = new Order();
for (OrderEvent e : eventStore.load(orderId)) {   // OrderPlaced, ItemAdded, OrderPaid ...
    order.apply(e);
}
```

- **Benefits and costs of event sourcing:**
  - You get a **complete audit trail** for free, you can **rebuild state as of any past date**, and you can create new read models later by replaying old events.
  - The costs are a different way of thinking, **event versioning** when the event format changes, and you can't simply query "all orders over 100" without a read model, which is why it is usually paired with CQRS.

**Follow-ups:**

### Q: Do you need event sourcing to use CQRS?
- No.
  - CQRS only means **separate read and write models**, and the write side can be a normal JPA database.
  - That is the most common setup.

- Event sourcing almost always needs CQRS, though, because the event store is great for writing and replaying, but bad for queries like searching or listing.

---

### Q: When should you NOT use CQRS or event sourcing?
- For simple **CRUD screens** where reads and writes look the same, like managing product categories.
  - The extra models, events and eventual consistency only add work and bugs.

- A good rule is to apply them to **one part** of the system that really needs them, like order history or reporting, not to the whole application.

---

### Q: How is event sourcing different from just publishing events?
- In **event-driven** systems, events are **messages** that tell other services something happened, while the service still stores its **current state** in normal tables.

- In **event sourcing**, the events **are the database**: they are the only source of truth, and the current state is calculated from them.

## MS 10 — Circuit breaker, retry, timeout, bulkhead, rate limiter — with Resilience4j (circuit breaker states, fallbacks)

**Answer:**
- When one service calls another over the network, the other side can be **slow, down or overloaded**.
  - Without protection, the caller's threads pile up waiting, and one failing service drags every service that calls it down with it, which is a **cascading failure**.

- The standard protections are a **timeout** (don't wait forever), **retry** (try again for short glitches), a **circuit breaker** (stop calling a service that keeps failing), a **bulkhead** (limit how many calls can be in flight to one service) and a **rate limiter** (limit how often we call it).
  - Each one can have a **fallback**, which is a backup answer, like a cached value.

- In Spring Boot I use **Resilience4j**, the replacement for the retired Netflix Hystrix.
  - You add annotations like `@CircuitBreaker` and `@Retry` to the method that makes the remote call, and you configure each instance in `application.yaml`.

**Key points:**
- **Timeout first:**
  - Every remote call needs a **connect and read timeout**, or a hanging service blocks your threads forever.
  - For a normal blocking `RestClient`, the timeout is set on the HTTP client.
  - Resilience4j's **TimeLimiter** only works with async methods that return a `CompletableFuture`.
```yaml
spring:
  http:
    serviceclient:
      exchange-rates:
        connect-timeout: 2s
        read-timeout: 3s
```

- **Retry only what can succeed next time:**
  - Retry **short, temporary failures** like a timeout or a 503, never a 400 or a 404, because those will fail again.
  - Use **backoff** (wait longer between attempts) so retries don't flood a struggling service, keep the number of attempts small, and retry only **idempotent** calls, like a GET.
```yaml
resilience4j:
  retry:
    instances:
      exchangeRates:
        max-attempts: 3                     # 1 call + 2 retries
        wait-duration: 500ms
        enable-exponential-backoff: true
        exponential-backoff-multiplier: 2   # waits 500ms, then 1s
        retry-exceptions:
          - com.shoplite.pricing.ExchangeRateUnavailableException
```

- **Circuit breaker states:**
  - It works like a **fuse box** in a house.
  - **CLOSED** is normal, and calls go through while the breaker counts failures.
  - When the **failure rate** passes a threshold (like 50% of the last 10 calls), it goes **OPEN** and rejects calls instantly with `CallNotPermittedException`, without touching the sick service.
  - After a wait time it goes **HALF_OPEN** and lets a few **trial calls** through: if they succeed, it closes again, and if they fail, it opens again.
```yaml
resilience4j:
  circuitbreaker:
    instances:
      exchangeRates:
        sliding-window-size: 10
        minimum-number-of-calls: 5
        failure-rate-threshold: 50
        wait-duration-in-open-state: 20s
        permitted-number-of-calls-in-half-open-state: 2
        record-exceptions:
          - com.shoplite.pricing.ExchangeRateUnavailableException
```

- **Fallback:**
  - This is what the method returns when the call fails or the breaker is open.
  - Good fallbacks are a **cached or last known value**, a sensible default, or a **clear "try later" error**.
  - In ShopLite, price conversion falls back to the **last known exchange rate**.
  - When you combine annotations, **Retry wraps the Circuit Breaker**, so put the `fallbackMethod` on `@Retry`.
  - If the circuit breaker had the fallback, it would swallow the error, and Retry would never retry.
```java
@Retry(name = "exchangeRates", fallbackMethod = "convertWithLastKnownRate")
@CircuitBreaker(name = "exchangeRates")
public ConvertedAmount convert(BigDecimal amount, String from, String to) { ... }
```

- **Bulkhead:**
  - The name comes from the walls inside a ship that stop one leak from flooding the whole ship.
  - It **limits concurrent calls** to one dependency, for example at most 20 calls to the payment provider at a time.
  - So if that provider gets slow, it can use up only those 20 threads, and the rest of the app keeps working.
```java
@Bulkhead(name = "paymentGateway")    // max-concurrent-calls in yaml
public PaymentResult charge(PaymentRequest request) { ... }
```

- **Rate limiter (client side):**
  - Resilience4j's `@RateLimiter` limits how often **we call** another service, for example to respect a third-party API quota of 10 calls per second.
  - This is different from the server-side rate limiting in Security 18, which protects **our own** API from clients.

**Follow-ups:**

### Q: Why use retry and a circuit breaker together, and in which order?
- Retry handles **short glitches**, and the circuit breaker handles **longer outages**.
  - Without a breaker, every request would retry against a dead service, multiplying the load on it, which is called a **retry storm**.

- In Resilience4j, the default order is **Retry → CircuitBreaker → RateLimiter → TimeLimiter → Bulkhead → method**, so every retry attempt passes through the breaker and is counted.
  - Once the breaker opens, further attempts fail instantly, and the fallback answers.

---

### Q: Spring Framework 7 has @Retryable built in. Do you still need Resilience4j?
- For **simple retries**, Spring 7's own **`@Retryable`** (switched on with `@EnableResilientMethods`) is enough, and it also offers **`@ConcurrencyLimit`**, which works like a simple bulkhead.
  - The old Spring Retry library is no longer needed.

- Spring itself has **no circuit breaker**, though.
  - For circuit breakers, rate limiters, time limiters, metrics and Actuator endpoints, Resilience4j is still the standard choice.

---

### Q: Should an open circuit breaker make the app's health check DOWN?
- Usually **not**.
  - If ShopLite reports DOWN just because the exchange-rate API is down, Kubernetes or the load balancer stops sending traffic to ShopLite, or restarts it, even though everything else in ShopLite works fine.

- So keep circuit breaker state on a **dashboard or alert**, through Actuator metrics like `resilience4j.circuitbreaker.state`, and keep it out of the liveness and readiness checks.
  - If you do add the breaker to `/actuator/health`, set **`allow-health-indicator-to-fail: false`**.

---

### Q: Is it safe to retry a POST call from one service to another?
- Only when the request **never reached** the other service.
  - If the connection was refused or the connect timed out, nothing happened on the other side, so a retry is safe.
  - In ShopLite, order-service retries `POST /reservations` only on **connection failures**.

- A **read timeout** or a 5xx is different: product-service may have already **committed** the stock reservation before the answer got lost.
  - Retrying then reserves the stock **twice**, so those failures go to the circuit breaker but are not retried.

- To retry those safely too, make the call **idempotent**: the caller sends an **idempotency key** (for example the order ID), and the receiver returns the earlier result instead of reserving again (MS 8).

## MS 11 — Actuator liveness/readiness probes; containerizing recap (Dockerfile vs Buildpacks — see Boot 13)

**Answer:**
- A platform like **Kubernetes** asks every instance two different questions.
  - The **liveness** probe asks "is this process still working, or is it stuck?", and if it fails, the instance is **restarted**.
  - The **readiness** probe asks "can this instance take requests right now?", and if it fails, the instance is only **taken out of the load balancer** until it recovers.

- Spring Boot Actuator exposes both as health groups, **`/actuator/health/liveness`** and **`/actuator/health/readiness`**, backed by the app's **availability state**.
  - They return **200** when UP and **503** when DOWN, which is exactly what a probe checks.

- For containers, you either write a **Dockerfile** (multi-stage build, small JRE base image, layered jar, non-root user) or let **Cloud Native Buildpacks** build the image with `mvnw spring-boot:build-image`, without any Dockerfile (Boot 13).
  - In ShopLite, every service gets these probes, and the containers come in M11.

**Key points:**
- **Availability states:**
  - Boot tracks **`LivenessState`** (`CORRECT` or `BROKEN`) and **`ReadinessState`** (`ACCEPTING_TRAFFIC` or `REFUSING_TRAFFIC`).
  - Readiness switches to accepting traffic only after the app has fully started, including `CommandLineRunner`s, so no request arrives while the app is still warming up.

- **Liveness must not check external systems.**
  - If the database is down and liveness includes it, Kubernetes **restarts every instance** at once, which doesn't fix the database and turns a database outage into a full outage.
  - Liveness should fail only when restarting the process itself would help.

- **Readiness may include what the service truly needs.**
  - In ShopLite, each service's readiness includes its own **database**, but **not** Redis (the cache is optional) and **not** other services.
  - If order-service went unready whenever product-service was down, one failure would cascade through the whole system.
```yaml
management:
  endpoint:
    health:
      probes:
        enabled: true
      group:
        liveness:
          include: livenessState
        readiness:
          include: readinessState,db
```

- **Graceful shutdown:**
  - When Kubernetes stops a pod, Boot switches readiness to **`REFUSING_TRAFFIC`**, stops taking new requests, and lets in-flight requests finish within `spring.lifecycle.timeout-per-shutdown-phase`.
  - `server.shutdown: graceful` has been the default since Boot 3.4.

- **The app can change its own state** by publishing an event, for example to refuse traffic during a maintenance task, or to report itself broken when it detects an unrecoverable error.
```java
AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);
```

- **Kubernetes wiring:**
  - The deployment points its probes at these paths.
  - A **startup probe** gives a slow-starting app time to boot before liveness checks begin, so it isn't killed during startup.
```yaml
livenessProbe:
  httpGet: { path: /actuator/health/liveness, port: 9001 }
readinessProbe:
  httpGet: { path: /actuator/health/readiness, port: 9001 }
startupProbe:
  httpGet: { path: /actuator/health/liveness, port: 9001 }
  failureThreshold: 30
  periodSeconds: 2
```

**Follow-ups:**

### Q: What is the difference between liveness, readiness and startup probes?
- **Liveness** failing means "restart me", **readiness** failing means "don't send me traffic for now", and the **startup** probe only runs during startup and holds back the other two until it succeeds.

- A typical mistake is a short liveness timeout on an app that takes 40 seconds to start, so Kubernetes kills it before it ever comes up.
  - The startup probe exists to fix exactly that.

---

### Q: Why shouldn't readiness include downstream services?
- If order-service reported unready whenever product-service was down, Kubernetes would pull **every** order-service instance out of the load balancer.
  - Clients would get connection errors instead of the clear **503** that the circuit breaker already returns, and the failure would spread up the call chain.

- Downstream failures belong to **circuit breakers, timeouts and fallbacks** (MS 10).
  - Readiness is about this instance's own ability to serve.

---

### Q: What happens to in-flight requests when a pod is stopped?
- Kubernetes sends **SIGTERM**.
  - With graceful shutdown, Boot flips readiness to refusing traffic, stops accepting new connections, and waits for running requests to finish, up to the shutdown timeout.

- Because Kubernetes removes the pod from its Service endpoints **asynchronously**, a few new requests can still arrive right after SIGTERM.
  - Teams often add a short **`preStop` sleep** (a few seconds) so the load balancer stops sending traffic before the app begins shutting down.

---

### Q: Dockerfile or Buildpacks for a Spring Boot service?
- **Buildpacks** need no Dockerfile, give secure and well-tuned defaults (JVM memory settings, non-root user, layered image), and make patching the base image easy across many services.
  - They're a good default when you have no special needs.

- A **Dockerfile** gives full control: a specific base image, extra OS packages or agents, or company build rules.
  - Either way, use a **layered jar** so dependency layers are cached and only the small application layer changes on each build.

## MS 12 — Securing service-to-service calls — Gateway TokenRelay, mTLS (Client Credentials already covered in Security 14) — do after Cloud 4 (needs the gateway)

**Answer:**
- Inside a microservice system you **don't trust the network**: a request that comes from "inside" isn't safe just because of where it came from.
  - This is called **zero trust**.
  - Every service checks **who is calling** and **what they're allowed to do**, even behind the gateway.

- A call can carry two kinds of identity.
  - The **user's** identity travels as the user's access token, which the gateway and the services **pass on** (token relay).
  - The **service's own** identity is either a **Client Credentials** token (Security 14) or a **client certificate** in **mTLS**.

- In ShopLite, the gateway validates the JWT and **forwards the `Authorization` header unchanged**. order-service passes the same token on to product-service, and every service validates it again with auth-service's public key.
  - The gateway's **`TokenRelay`** filter is for the other setup, where the gateway logs the user in itself, as a BFF.

**Key points:**
- **Two ways a gateway handles user tokens.**
  - As a **resource server** (ShopLite), the client already sends a bearer token, the gateway checks it, and the header simply travels on.
  - As an **OAuth2 client** (`oauth2Login`, a BFF), the browser only has a **session cookie**, the gateway holds the tokens, and the **`TokenRelay`** filter adds `Authorization: Bearer <access token>` to the downstream request.
  - It also refreshes the token when it expires.
```yaml
spring:
  cloud:
    gateway:
      server:
        webflux:
          routes:
            - id: orders
              uri: lb://order-service
              predicates:
                - Path=/api/orders/**
              filters:
                - TokenRelay=
```

- **Relaying the token between services:**
  - When order-service calls product-service for a user, it sends the **same user token** along. product-service then knows the **real user**, checks `order:create`, and can audit who reserved the stock.
  - ShopLite does this with a request interceptor on the HTTP service group.
```java
builder.requestInterceptor((request, body, execution) -> {
    if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt) {
        request.getHeaders().setBearerAuth(jwt.getToken().getTokenValue());
    }
    return execution.execute(request, body);
});
```

- **The weakness of plain relay:**
  - The same token works at **every** service that accepts its audience.
  - If one service leaks it, it can be replayed anywhere.
  - **Token Exchange** (RFC 8693) fixes that: the service swaps the user's token for a new one with a **narrow audience and scopes**, meant only for the next service.

- **Calls without a user** use the service's own identity.
  - A scheduled job or an outbox relay has no user token to relay, so it gets a **Client Credentials** token for itself, and the downstream service checks the service's permissions (Security 14).

- **mTLS (mutual TLS):**
  - In normal TLS only the server shows a certificate.
  - In mTLS **both sides** do, so product-service knows the caller really is order-service, and the traffic is **encrypted**.
  - Spring Boot sets it up with **SSL bundles**.
  - The server requires a client certificate, and the calling client presents one from the same internal CA.
```yaml
spring:
  ssl:
    bundle:
      jks:
        internal:
          keystore: { location: file:secrets/tls/order-service.p12, password: ${TLS_PASSWORD}, type: PKCS12 }
          truststore: { location: file:secrets/tls/ca.p12, password: ${TLS_PASSWORD}, type: PKCS12 }
server:
  ssl:
    bundle: internal
    client-auth: need          # no valid client certificate -> TLS handshake fails
```

- **In practice, a service mesh** (Istio, Linkerd) usually does mTLS for you.
  - A **sidecar proxy** next to each service handles the certificates, **rotates** them automatically and enforces rules like "only order-service may call product-service", without any change to the application code.

**Follow-ups:**

### Q: The gateway already validated the token. Why does each service validate it again?
- Because the services are still **reachable without the gateway**, through another service, a misconfigured route or someone inside the network.
  - If a service trusted every request "because the gateway checked it", one gap would open all of them.

- Validating a JWT is cheap: it's a signature check with a cached public key, with no call to auth-service.
  - And only the service knows its own fine-grained rules, like `product:write` or "only the order's owner".

---

### Q: Token relay or Client Credentials — when do you use which?
- Use **token relay** when the downstream service must act **for the user** and apply the user's permissions, as when order-service reserves stock for the user placing the order.

- Use **Client Credentials** when the call is the **service's own job**, with no user, like a nightly sync or an outbox relay.
  - Mixing them up either loses the user's identity or gives a background job a user's powers.

---

### Q: If you have JWTs, do you still need mTLS?
- They answer different questions.
  - A **JWT** says **which user** (and with what permissions) a request is for.
  - **MTLS** proves **which service** is on the other end of the connection, and encrypts the traffic.

- Many systems use both: mTLS between services (often through a mesh) plus the user's JWT inside the request.
  - Then a stolen token alone isn't enough, because the attacker also needs a valid service certificate.

---

### Q: What is a service mesh, and why is it popular for this?
- A **service mesh** puts a small **proxy (sidecar)** next to every service instance, and all traffic goes through these proxies.
  - They do **mTLS, retries, timeouts and traffic rules** outside the application code.

- For security, the big win is that **certificates are issued and rotated automatically**, and access rules are central.
  - Doing mTLS by hand in every Spring service means managing keystores, expiry and rotation yourself.

## MS 13 — Distributed caching — @Cacheable with Redis, cache-aside, TTL and invalidation

**Answer:**
- A **distributed cache** like **Redis** keeps frequently read data in memory, outside the application, so every instance of a service shares the same cache.
  - With a local in-memory cache, each instance would hold its own copy, and an update on one instance would leave the others **stale**.

- The usual pattern is **cache-aside**: the app first looks in the cache, and on a **miss** it reads the database and stores the result.
  - In Spring this is one annotation, **`@Cacheable`**, and Spring Boot auto-configures a Redis-backed `CacheManager` once `spring-boot-starter-data-redis` and `spring-boot-starter-cache` are on the classpath.

- The hard part is **invalidation**: every write must **evict** the cached entry (`@CacheEvict`), and a **TTL** (time to live) limits how long a stale entry can survive if an eviction is ever missed.
  - In ShopLite, product-service caches `GET /api/products/{id}` and evicts on update, restock, delete and stock reservation.

**Key points:**
- **`@EnableCaching`** turns on the caching proxy, and **`@Cacheable`** caches the method's return value under a key.
  - A second call with the same key returns the cached value without running the method, so no SQL is executed.
```java
@Cacheable(cacheNames = "products", key = "#id")
public ProductDetails getProductDetails(Long id) {
    return ProductDetails.from(getProduct(id));
}
```

- **Cache a DTO, not the JPA entity.**
  - An entity carries lazy associations and Hibernate proxies, which break or leak data when serialized.
  - A small **record** is safe, and storing it as **JSON** (instead of Java serialization) keeps it readable in `redis-cli` and works across versions.

- **`@CacheEvict`** removes an entry when the data changes.
  - When one call changes many products, like a stock reservation for a whole order, you can evict each id **programmatically** through the `Cache` API, or use `allEntries = true` for bulk updates where you don't know the ids.
```java
@CacheEvict(cacheNames = "products", key = "#id")
public Product restock(Long id, int quantity) { ... }
```

- **Evict after commit.**
  - If the cache is evicted before the database transaction commits, a concurrent reader can load the **old** row and put it back in the cache.
  - Making the cache manager **transaction-aware** defers evictions until after the commit, and skips them if the transaction rolls back.

- **TTL and key prefix** are set in configuration with `spring.cache.redis.time-to-live` and `key-prefix`.
  - The TTL is the **safety net**: even if an eviction fails, the stale entry disappears after, say, 10 minutes.

- **The cache must be optional.**
  - A **`CacheErrorHandler`** (for example Spring's `LoggingCacheErrorHandler`) logs Redis errors and lets the call fall through to the database.
  - So a Redis outage makes reads slower, but doesn't fail requests or mark the service DOWN.

**Follow-ups:**

### Q: What is the difference between cache-aside, write-through and write-behind?
- In **cache-aside** (lazy loading), the application reads from the cache and loads from the database on a miss, and writes go to the database and evict the cache.
  - It's the most common pattern, and it's what `@Cacheable` plus `@CacheEvict` gives you.

- In **write-through**, every write updates the cache **and** the database at the same time, so the cache is always warm.
  - In **write-behind**, the write goes to the cache first, and the database is updated later in the background, which is fast but can lose data if the cache crashes.

---

### Q: Why evict on update instead of updating the cache with @CachePut?
- **Eviction is simpler and safer.**
  - With `@CachePut`, two concurrent updates can write to the cache in the wrong order, leaving an older value there, while an eviction just forces the next reader to load the current row.

- `@CachePut` makes sense when the method returns exactly what readers need and writes are rare.
  - For data that changes often, like stock, evict and let the next read refill the cache.

---

### Q: What is a cache stampede, and how do you prevent it?
- A **cache stampede** happens when a popular entry expires and many requests miss at the same moment, so they all hit the database together.
  - With a hot product on a sale day, that can overload the database.

- In Spring, **`@Cacheable(sync = true)`** lets only one thread per instance load the value while the others wait.
  - Other options are adding a **random jitter** to TTLs so entries don't expire together, or **refreshing** hot entries before they expire.

---

### Q: What data should you not cache?
- Don't cache data that must be **exactly current**, like the stock check inside the reservation itself, because a stale value could oversell.
  - ShopLite caches the product page, but the reservation always locks and reads the real row from the database.

- Also avoid caching **per-user or sensitive data** under shared keys, and large lists with many filter combinations, because the hit rate is low and invalidation becomes hard.
