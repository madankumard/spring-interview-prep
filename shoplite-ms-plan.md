# ShopLite-MS — Architecture Plan

Initial plan for splitting the `shoplite/` monolith into `shoplite-ms/`. It's a living
document, so it can change as we build.

## 1. Bounded contexts

| Monolith package | Business capability | Goes to |
|---|---|---|
| `product`, `review`, `pricing` | **Catalog**: what we sell, its price and reviews | **product-service** |
| `order`, `payment`, `notification`, `tax` | **Ordering**: placing, paying for and tracking orders | **order-service** |
| `security` (users, JWT, refresh tokens, lockout, login rate limit) | **Identity**: who you are | **auth-service** |
| `web`, `monitoring`, `common`, `config` | Cross-cutting | **copied** into each service (no shared lib) |
| `playground`, `injection`, `lifecycle`, `concurrency`, `cart`, `admin`, `report` | Learning demos | **left behind** in the monolith |

## 2. Services

| Service | Port | Owns |
|---|---|---|
| **auth-service** | 9000 | issues JWTs, JWKS endpoint, login, refresh, logout |
| **product-service** | 9001 | products, **stock**, reviews, currency conversion |
| **order-service** | 9002 | orders, order items, notes, payment attempts, notifications |
| **config-server** | 8888 | serves `config-repo/` (native backend, HTTP Basic `config-client`) |
| **discovery-server** (Eureka) | 8761 | service registry |
| **gateway** | 8080 | single entry point for clients |
| Postgres | 5433 | one container, three databases |
| Redis | 6379 | product cache (M4b) |
| Zipkin | 9411 | tracing UI |

Decisions:
- **Stock stays in product-service.** An inventory-service is an optional later split.
- **Payment stays inside order-service.**
- **No shared `common` module.** Small cross-cutting classes are copied into each service,
  so the services don't depend on each other's code.

## 3. Data ownership (database per service)

- One Postgres 18 container (port 5433, volume `shoplite-ms-pgdata`) with three databases,
  each with its own user: `auth_db`, `product_db`, `order_db`.
- Connection details (host `localhost`, port `5433`; created by `docker/postgres/init.sql`):

  | Purpose | Database | Username | Password |
  |---|---|---|---|
  | product-service | `product_db` | `product_user` | `product_pass` |
  | auth-service | `auth_db` | `auth_user` | `auth_pass` |
  | order-service | `order_db` | `order_user` | `order_pass` |
  | Admin (all databases) | `postgres` | `postgres` | `postgres` |

  - Each service user can connect only to its own database (`REVOKE CONNECT ... FROM PUBLIC`).
  - In DBeaver, log in as `postgres` and tick **Show all databases** to browse all three.
  - `init.sql` runs only on an empty volume. After changing it, run `docker compose down -v`.
- Monolith database (separate container from `shoplite/compose.yaml`, host `localhost`,
  port `5432`, volume `shoplite-pgdata`):

  | Purpose | Database | Username | Password |
  |---|---|---|---|
  | ShopLite monolith (all tables) | `shoplite` | `shoplite` | `shoplite` |

  - One database and one user own every table (products, orders, users, ...), which is
    the "shared database" that the split removes.
  - It's created from the `POSTGRES_DB/USER/PASSWORD` environment variables; there's no init script.
  - Both containers can run at the same time, because they use different ports and volumes.
- Monolith migrations divided between the services, each starting again at V1:
  - product-service: V1–V4, V9, V11 (products, reviews, stock, audit, version)
  - order-service: V5–V8, V10 (orders, notes, status/payment/shipping, feed index, payment attempts)
  - auth-service: V12–V14 (app users, refresh tokens, login lockout)
- `OrderItem` loses its `@ManyToOne Product` and stores `productId` plus a **snapshot**
  of the product name and unit price, copied when the order is placed. There is no
  foreign key across services.

## 4. Communication

```
Client ──► gateway :8080 ──► auth-service      /api/auth/**
                         ├─► product-service   /api/products/**
                         └─► order-service     /api/orders/**, /api/payments/**

order-service ──REST (@HttpExchange + Resilience4j)──► product-service
      • GET product (name and price for the snapshot)
      • POST reserve stock / release stock   ← Saga steps

every service ──fetch public keys──► auth-service /.well-known/jwks.json
order-service ──outbox relay (scheduled)──► product-service   (MS 7/8 code revisit)
```

- **Sync REST** is used where order-service needs an answer right away (product exists,
  price, enough stock).
- **Stock reservation (M3):** `POST /api/products/reservations` reserves all lines of one order
  in one product-service transaction and returns the name + price snapshot. order-service
  relays the caller's JWT, and the endpoint requires `order:create`.
- **Resilience (M4):** order-service wraps the reservation call in circuit breaker + retry
  `productService`. 404/409 are business answers and don't count as failures. Retry happened
  only on connection failures while `POST /reservations` was not idempotent; since MS 8 it also covers read
  timeouts and 5xx (`RetryableCatalogFailurePredicate`), never an open circuit. An open circuit returns 503 with
  `Retry-After`; there is no fake fallback.
- **Caching (M4b):** product-service caches `GET /api/products/{id}` in Redis (`ProductDetails` record as
  JSON, TTL 10m). Every write evicts after commit (transaction-aware cache), and Redis errors fall
  through to the database. The reservation itself always reads the locked DB row, never the cache.
- **Config (M6):** config-server uses the **native** backend (`file:../config-repo/`), not Git, so
  edits show up without a commit and it never touches the working repo. `config-repo/application.yaml`
  holds what every service shares (probes, graceful shutdown, JPA defaults, log pattern);
  `<service>.yaml` holds the rest. Each service keeps only port, name and `spring.config.import`
  locally, and fails to start without config-server. With `fail-fast` + `spring.cloud.config.retry` (local
  `application.yaml`, ~1.5 min of retries), all six apps can be started together (IntelliJ Compound run configuration). No Spring Cloud Bus (no broker): refresh per
  instance with `POST /actuator/refresh` (ops token).
- **Discovery (M7):** discovery-server (Eureka, 8761, HTTP Basic `eureka-client`) has its own local
  config (no config-server), so it starts without other dependencies. It runs standalone: `eureka.instance.hostname: localhost` and `defaultZone` pointing to itself, so it skips itself as a peer (otherwise it replicates every heartbeat to `localhost:8761` without credentials and logs 401s). Client settings live in
  `config-repo/application.yaml` with fast dev timings (5s heartbeat/fetch, 15s lease, self-preservation
  off). order-service pins `spring.http.clients.imperative.factory: jdk`, because the Eureka client brings
  Apache HttpClient 5, which Boot would pick instead.
  Start order: config-server, discovery-server, auth, product, order.
- **Gateway (M8):** reactive Spring Cloud Gateway (`spring-cloud-starter-gateway-server-webflux`, properties under
  `spring.cloud.gateway.server.webflux`), routes in `config-repo/gateway.yaml` (refreshable). Routes: `product-sales`
  (`GET /api/products/*/sales` → order-service, `order: -1`), `products`, `orders` (`/api/orders/**`, `/api/payments/**`),
  `auth` (`/api/auth/**`, `/api/me/**`), all `lb://`. The gateway is a **resource server** (coarse check: valid JWT;
  public: login, refresh, `GET /api/products/**`) and forwards `Authorization` unchanged; services keep their own rules.
  `RequestRateLimiter` with Redis, key = JWT subject or client IP (products and order reads 5/s burst 10, `orders-place` = `POST /api/orders` 1/s burst 3, auth has its
  own Bucket4j limit). `RequestIdWebFilter` (a `WebFilter` before security, so 401/403 are logged too) sets a validated
  `X-Request-Id` (client value kept only if `[A-Za-z0-9-]{1,64}`), which every service reuses in its logs. Services register
  as `eureka.instance.hostname: localhost`, because the gateway's Netty DNS resolver can't resolve the Windows PC name.
  auth-service uses `server.forward-headers-strategy: native` (in `config-repo/auth-service.yaml`) so its login limit sees
  the real client IP from `X-Forwarded-For`, not the gateway's. The gateway only sends `X-Forwarded-For` when
  `spring.cloud.gateway.server.webflux.trusted-proxies` is set (since Gateway 4.1); it names the proxies in front of the
  gateway (none locally), so a client's own `X-Forwarded-For` is dropped and the real client address is written.
  Security has the services' three chains in WebFlux form (actuator incl. `/actuator/gateway/**`, `/api/**`, deny
  the rest), stateless via `NoOpServerSecurityContextRepository` + `NoOpServerRequestCache`, and the same problem+json
  401/403 bodies. `/actuator/gateway/routes` needs `management.endpoint.gateway.access: read-only` (off by default).
  TokenRelay (gateway as OAuth2 client / BFF) and mTLS: out of scope, see §8. Start order: config-server, discovery-server, auth,
  product, order, gateway.
- **Tracing (M9):** `spring-boot-starter-zipkin` (Brave bridge + Zipkin reporter) in auth, product, order and gateway; config-server and discovery-server are not traced. Shared settings in `config-repo/application.yaml`: sampling 1.0, endpoint `http://localhost:9411/api/v2/spans`, Spring Security observations off (`management.observations.enable`). W3C `traceparent` propagation (default). product- and order-service drop HTTP client observations without a parent (`ObservationPredicate`), because Eureka heartbeats use Boot's instrumented `RestClient.Builder` and would add a trace every 5s. order-service: `spring.task.execution.propagate-context: true` (the `@Async` listener keeps the trace; Boot combines it with the security `TaskDecorator`). gateway: `spring.reactor.context-propagation: auto`, and `RequestIdWebFilter` tags the server span `request.id`, so a client's `X-Request-Id` finds its trace in Zipkin. The servlet `RequestIdFilter` runs at `HIGHEST_PRECEDENCE + 2`, after Boot's `ServerHttpObservationFilter` (+1), so its log lines carry the trace ID. `X-Request-Id` stays as the client-facing correlation ID next to the trace ID.
- **Saga (M10, MS 5/6 code):** `OrderPlacementSaga` in order-service orchestrates: (1) reserve stock under a UUID
  `reservationId` that order-service picks (`POST /api/products/reservations`, product-service records it in
  `stock_reservations` + `stock_reservation_lines`, status `RESERVED`), (2) save the order `PLACED` with that
  `reservation_id` (Flyway V2), (3) charge. Declined: the order is kept as `CANCELLED` (no rollback), and the
  compensation `DELETE /api/products/reservations/{id}` puts the stock back (`RELEASED`; a second call is a no-op 204,
  unknown id 404, same `order:create` authority). Each step is its own short transaction; none is open during a remote
  call. A failed step 2 releases directly (no order row to attach an outbox event to). A gateway error other than a
  decline leaves the order `PLACED` (no sweeper yet).
- **Outbox (M10, MS 7 code):** `markCancelled` writes `CANCELLED` and an `outbox_events` row (`STOCK_RELEASE_REQUESTED`,
  order + reservation ID) in one transaction (Flyway V3). `OutboxRelay` (`@Scheduled`, every 20s, batch 10) locks due rows
  with `FOR UPDATE SKIP LOCKED`, sends `DELETE /api/products/reservations/{id}`, and sets `sent_at`; a failure bumps
  `attempts`, stores `last_error` and backs off 2s → 60s, error log from attempt 10. The relay has no user, so it sends
  order-service's own token: machine account `order-service` (role `SERVICE` → `stock:release`, auth-service V3),
  login with HTTP Basic through the `auth-service` HTTP service group, token cached until 30s before expiry.
  product-service now requires `stock:release` for the release. Scheduled-task observations are off; the relay opens a
  `shoplite.outbox.relay` observation only per sent event. Sent rows are not cleaned up yet.
- **Idempotent reserve (M10, MS 8 code):** the reservation ID is the idempotency key. `StockReservationService.reserve`
  looks it up first: same lines → returns the reservation again (names and prices re-read), stock unchanged; other lines
  or already `RELEASED` → 409 `reservation-conflict`. Two concurrent calls with one ID: the primary key rejects the
  second insert, its transaction (stock included) rolls back, and `ProductController` runs it once more as a replay.
  order-service's retry now covers timeouts and 5xx. Still open: when all retries of step 1 fail but the reservation
  did commit, nothing releases it (no order row, and an immediate release can run before the slow reserve commits).
- `GET /api/products/{id}/sales` lives in order-service (it reads order items); the gateway
  gets a specific route for it in M8.
- **Security:** auth-service signs tokens with the private key. Every other service (and the gateway) is a
  resource server that validates tokens with the public key from JWKS
  (`jwk-set-uri`). TokenRelay and mTLS are out of scope (§8).
- **No Kafka** (separate project): async work goes through the outbox relay over REST.

## 5. Build order (each milestone ends runnable)

| # | Milestone | Covers |
|---|---|---|
| M0 | Tag `monolith-final`; parent pom; `compose.yaml` with Postgres (3 databases) | — |
| M1 | **product-service** running on its own, tested in Postman | MS 2, 3 |
| M2 | **auth-service** issuing tokens; product-service validates them via JWKS | — |
| M3 | **order-service** calling product-service over REST, with the product snapshot | MS 4, Cloud 5 |
| M4 | Resilience4j on order → product | MS 10 |
| M4b | Redis cache for product lookups in product-service (TTL, eviction on update) | MS 13 |
| M5 | Liveness and readiness probes on every service | MS 11 |
| M6 | config-server | Cloud 2 |
| M7 | discovery-server; order-service finds product-service by name | Cloud 3 |
| M8 | gateway in front (routes, JWT check, Redis rate limit); TokenRelay and mTLS out of scope (§8) | Cloud 4, MS 12 |
| M9 | Tracing with Zipkin | Cloud 6 |
| M10 | Saga, Outbox and idempotent-consumer code | MS 5–8 code |
| M11 | Everything in docker-compose; contract test between order and product | Test 11 |

- Until M7, services call each other with hard-coded `localhost` URLs, on purpose, so the
  need for service discovery is felt before Eureka fixes it. From M7, order-service calls
  `lb://product-service` (HTTP service group + Spring Cloud LoadBalancer, no Java change).
- M0–M3 are the initial setup that Claude creates (moving the monolith code), one service
  at a time after a short discussion. From M4 on, new code is shown in chat and typed by hand.

## 6. Repo layout

```
shoplite-ms/
├── pom.xml                 parent (Boot 4.2.1, Spring Cloud 2026.0.1 BOM, Java 25)
│                           Cloud 2026.0.x is built on Boot 4.2; the monolith stays on 4.1.2
├── compose.yaml            postgres, redis (product cache M4b + gateway rate limit M8), zipkin (M9)
├── docker/postgres/init.sql   creates auth_db, product_db, order_db + users
├── secrets/jwt/            key pair (auth-service only needs the private key)
├── auth-service/
├── product-service/
├── order-service/
├── config-server/          (M6)
├── config-repo/            (M6) shared YAML served by config-server
├── discovery-server/       (M7)
└── gateway/                (M8)
```

## 7. Open for later

- Extract inventory-service from product-service (stock writes vs catalog reads).
- Extract payment-service from order-service (longer Saga).
- One Postgres container per service instead of one shared container.

## 8. Out of scope (separate project later)

Decided while doing MS 12 (notes only in `notes/microservices.md`):

- **Gateway TokenRelay with Keycloak.** Keycloak in Docker as the OAuth2 authorization server, a gateway with
  `oauth2Login` (BFF: the browser only gets a session cookie) and the `TokenRelay=` filter adding the access token to
  downstream calls. Not in shoplite-ms because auth-service issues JWTs directly (no authorization-code login), so it
  needs either Keycloak or turning auth-service into a Spring Authorization Server.
- **mTLS between services.** An internal CA plus a certificate per service, Spring Boot SSL bundles
  (`server.ssl.bundle`, `server.ssl.client-auth: need`, `spring.http.clients.ssl.bundle`), so product-service only
  accepts callers with a valid certificate. Not in shoplite-ms because it touches every hop (gateway, order-service,
  Eureka registration and health checks over HTTPS); in practice a service mesh (Istio, Linkerd) does this.
