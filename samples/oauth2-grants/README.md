# OAuth2 grants sample (Security 14)

Three Spring Boot 4.1 apps that show **Authorization Code + PKCE** (clerk logs in and lets order-service read **clerk's** reservations from inventory-service) and **Client Credentials** (order-service calls inventory-service **as itself**, with no user).

| App | Port | OAuth2 role | Shows |
|---|---|---|---|
| `auth-server` | 9000 | Authorization server (Spring Authorization Server, configured only in YAML) | Login page, consent page, `/oauth2/token`, JWKS |
| `inventory-service` | 8083 | Resource server | Accepts only tokens with scope `inventory:read`. `/my-reservations` returns the data of the token's user (`sub`); `/{sku}` returns public stock |
| `order-service` | 8082 | Client (two registrations) | `shoplite`: user login with Authorization Code + PKCE, then reads **clerk's** reservations from inventory-service with **clerk's** token; `inventory`: Client Credentials call to inventory-service with the **service's own** token |

## Run

- Open `samples/oauth2-grants/pom.xml` in IntelliJ as a project; it imports all three modules.

- Start **auth-server first**, because order-service reads `http://localhost:9000/.well-known/openid-configuration` at startup. Then start inventory-service and order-service.

- User: `clerk` / `clerk-pass`. Clients: `order-web` / `order-web-secret` (Authorization Code), `order-service` / `order-service-secret` (Client Credentials).

## Steps & Verify

1. In IntelliJ, open `samples/oauth2-grants/pom.xml` as a project. Run `AuthServerApplication` **first**, then open `http://localhost:9000/.well-known/openid-configuration` in the browser.
   → Expect: JSON with `"issuer": "http://localhost:9000"`, `token_endpoint`, `jwks_uri` and `grant_types_supported`.

2. Run `InventoryServiceApplication`, then `OrderServiceApplication`.
   → Expect: `Tomcat started on port 8083` and `Tomcat started on port 8082`. If order-service fails with a connection error to 9000, auth-server isn't running yet.

3. In an **incognito** browser window, open `http://localhost:8082/me`.
   → Expect: you land on the auth server's login page at `localhost:9000/login`. The order-service console shows `DEBUG ... Redirecting to http://localhost:9000/oauth2/authorize?response_type=code&client_id=order-web&scope=openid%20profile%20inventory:read&state=...&code_challenge=...&code_challenge_method=S256`. That's **PKCE**: only the hash of the verifier travels through the browser.

4. Log in as `clerk` / `clerk-pass`.
   → Expect: a **consent page** saying order-web wants access, with two checkboxes: `profile` and `inventory:read`. This is clerk, the **resource owner**, deciding what the client may do. Tick **both** and click **Submit Consent**.
   → Expect: you're back at `http://localhost:8082/me` with JSON like this:
   - `"user": "clerk"`.
   - `idTokenClaims` with `"aud": ["order-web"]`, `"azp": "order-web"` and a `nonce`.
   - `"accessTokenScopes": ["openid", "profile", "inventory:read"]`.
   - `accessTokenExpiresAt` about 5 minutes ahead.

   The auth-server console shows `Securing POST /oauth2/token`. That's order-service swapping the code for tokens on the back channel, which the browser never sees.

5. **Complete flow 1: the client uses clerk's token on the resource server.** In the same window, open `http://localhost:8082/api/orders/my-reservations`.
   → Expect:
   ```json
   {"owner":"clerk","client":"order-web","scopes":["openid","profile","inventory:read"],
    "reservations":[{"sku":"SKU-1001","quantity":2},{"sku":"SKU-1002","quantity":1}]}
   ```
   inventory-service logs `Reservations for 'clerk' requested by client 'order-web' with scopes [openid, profile, inventory:read]`. order-service sent **clerk's** access token. inventory-service read `sub = clerk` from the token, not from the URL, and returned **clerk's** data. That's the whole point of OAuth2: the resource owner (clerk) let the client (order-service) read their data on the resource server (inventory-service), and order-service never saw clerk's password. After 5 minutes the access token expires, and order-service renews it with the **refresh token** on its own.

6. In the same window, open `http://localhost:8082/api/orders/stock/SKU-1001`.
   → Expect: `{"sku":"SKU-1001","available":42,"calledBy":"order-service","scopes":["inventory:read"]}`. inventory-service logs `Stock check for SKU-1001 by 'order-service' with scopes [inventory:read]`: this time the **service** called, not clerk. Reload the page. auth-server logs **no** new `POST /oauth2/token`, because the token is cached until it expires.

7. Do Client Credentials by hand in Postman: `POST http://localhost:9000/oauth2/token`, Authorization → **Basic Auth** `order-service` / `order-service-secret`, Body → **x-www-form-urlencoded** with:
   - `grant_type` = `client_credentials`
   - `scope` = `inventory:read`

   → Expect: `200 OK` with `access_token`, `"token_type": "Bearer"`, `"expires_in": 299` and `"scope": "inventory:read"`. There's **no** `refresh_token`, because with no user involved the service can simply ask again.

8. `GET http://localhost:8083/api/inventory/SKU-1001` with Authorization → **Bearer Token** = that access token.
   → Expect: `200 OK`, `"calledBy": "order-service"`. Send it again with **No Auth**.
   → Expect: `401` with header `WWW-Authenticate: Bearer resource_metadata="..."`.
   Now send `GET http://localhost:8083/api/inventory/my-reservations` with the same Bearer token.
   → Expect: `200 OK` with `"owner": "order-service"` and `"reservations": []`. The token belongs to the service, not to clerk, so it can't see clerk's reservations. **The token decides whose data you get.**

9. (Break it: deprecated flow) Same request as step 7, but use these body fields instead:
   - `grant_type` = `password`
   - `username` = `clerk`
   - `password` = `clerk-pass`

   → Expect: `400` with `"error": "unsupported_grant_type"`. Spring Authorization Server doesn't implement the password grant at all, and the implicit flow (`response_type=token`) gets `400` as well.

10. (Break it: PKCE required) In the same browser window, while still logged in on the auth server, open:
   `http://localhost:9000/oauth2/authorize?response_type=code&client_id=order-web&scope=openid&state=abc&redirect_uri=http://localhost:8082/login/oauth2/code/shoplite`
   → Expect: the address bar ends at the order-service callback with `error=invalid_request&error_description=OAuth 2.0 Parameter: code_challenge`. The auth server refuses a code request without PKCE because of `require-proof-key: true`.

11. (Break it: scope) In `inventory-service` `SecurityConfig`, change `SCOPE_inventory:read` to `SCOPE_inventory:write` and restart inventory-service. Repeat step 8 with a fresh token from step 7.
    → Expect: `403` with `WWW-Authenticate: Bearer error="insufficient_scope"`. The token is valid, but the client was never granted that scope. Change it back and restart inventory-service.

12. (Break it: the resource owner says no) Restart **auth-server**. It keeps consents in memory, so a restart makes it ask again. Close the incognito window, open a new one, and go to `http://localhost:8082/me`. Log in as clerk, and on the consent page tick **only `profile`**, leaving `inventory:read` **unticked**.
    → Expect: `/me` shows `"accessTokenScopes": ["openid", "profile"]`. Now open `http://localhost:8082/api/orders/my-reservations`.
    → Expect: an error page (`500`), and the order-service console shows `HttpClientErrorException$Forbidden: 403 Forbidden`. inventory-service refused clerk's token because clerk **didn't consent** to `inventory:read`. The client can only do what the resource owner allowed.

Tip: use an incognito window. Both servers run on `localhost`, and browsers share cookies across ports, which is why order-service names its cookie `ORDER_SESSION` (the YAML comment explains it).

Tip: keep **Chrome DevTools closed** during login. With DevTools open, Chrome quietly calls `localhost:9000/.well-known/appspecific/com.chrome.devtools.json`. The auth-server saves that call as "the page to return to after login", replacing the saved `/oauth2/authorize` request, so after login you land on a 404 page. If that happens, open `http://localhost:8082/me` again. You are already logged in, so the flow carries on to the consent page.

════════════════════════════════════════════════════════════════════════

## OAuth2 roles in this sample

**The 4 roles at a glance**

| OAuth2 role | Who in the sample | Address | In plain words |
|---|---|---|---|
| **Resource owner** | **clerk**, a human in the browser | (none, it's a person) | Owns the data and **gives permission** |
| **Client** | **order-service** | `http://localhost:8082` | The app that **wants a token** and uses it |
| **Authorization server** | **auth-server** | `http://localhost:9000` | **Logs users in** and **issues tokens** |
| **Resource server** | **inventory-service** | `http://localhost:8083` | The API that **accepts tokens** and returns data |

════════════════════════════════════════════════════════════════════════

**1. Authorization server: auth-server (`http://localhost:9000`)**

- No controllers are written. Spring Authorization Server creates every endpoint below from `auth-server/src/main/resources/application.yaml`, which defines the user `clerk` and two clients, `order-web` and `order-service`.

| Endpoint | Who calls it | Why |
|---|---|---|
| `GET /.well-known/openid-configuration` | order-service (at startup), inventory-service (on the first token) | The "menu": lists every URL below so nobody has to hard-code them |
| `GET /oauth2/authorize?...` | **Browser**, redirected there by order-service | Starts the login. Sends you to `/login`, then shows the consent page |
| `GET /login`, `POST /login` | **Browser** | clerk types the password **here and only here** |
| `POST /oauth2/token` | **order-service**, server to server | Flow 1: swaps `code` + `code_verifier` for tokens at login, and later swaps the **refresh token** for a new access token when clerk's expires (`grant_type=refresh_token`). Flow 2: swaps the client ID and secret for a token (`grant_type=client_credentials`) |
| `GET /oauth2/jwks` | order-service, inventory-service | Hands out the **public key** for checking token signatures |
| `GET /userinfo` | A client holding clerk's access token | Returns clerk's profile. Not used in this sample |

════════════════════════════════════════════════════════════════════════

**2. Client: order-service (`http://localhost:8082`)**

- It's registered with auth-server **twice**, once per grant. In `order-service/src/main/resources/application.yaml`:

| Registration name in order-service | `client-id` at auth-server | Grant | Used by endpoint |
|---|---|---|---|
| `shoplite` | `order-web` | `authorization_code` + PKCE | `GET /me`, `GET /api/orders/my-reservations` (clerk's token) |
| `inventory` | `order-service` | `client_credentials` | `GET /api/orders/stock/{sku}` (the service's own token) |

- **Endpoints it exposes:**

| Endpoint | Written by | Who calls it | What happens |
|---|---|---|---|
| `GET /me` | you (`OrderController`) | Browser | Needs a login, so it starts flow 1. Afterwards it returns clerk's ID-token claims and access-token scopes |
| `GET /oauth2/authorization/shoplite` | Spring (`oauth2Login`) | Browser | Creates `state`, `nonce` and the PKCE `code_verifier`, then redirects to `9000/oauth2/authorize` with the `code_challenge` |
| `GET /login/oauth2/code/shoplite?code=...&state=...` | Spring (`oauth2Login`) | Browser, redirected by auth-server | The **callback**. Checks `state`, then swaps the code at `9000/oauth2/token` |
| `GET /api/orders/my-reservations` | you (`OrderController`) | Browser | Calls inventory-service with **clerk's** access token, so it gets **clerk's** data (flow 1) |
| `GET /api/orders/stock/{sku}` | you (`OrderController`) | Browser | Calls inventory-service with **its own** client_credentials token, not clerk's (flow 2) |

- **Calls it makes:**
  - `POST http://localhost:9000/oauth2/token` to get tokens: code exchange, refresh, and client credentials.
  - `GET http://localhost:9000/oauth2/jwks` to verify the ID token.
  - `GET http://localhost:8083/api/inventory/my-reservations` with `Authorization: Bearer <clerk's token>`.
  - `GET http://localhost:8083/api/inventory/{sku}` with `Authorization: Bearer <order-service's token>`.

════════════════════════════════════════════════════════════════════════

**3. Resource server: inventory-service (`http://localhost:8083`)**

| Endpoint | Who calls it | Rule |
|---|---|---|
| `GET /api/inventory/my-reservations` | order-service with **clerk's** token (flow 1) | Same 401/403 rules. Returns the reservations of the token's **`sub`**: clerk's token → clerk's reservations, a service token → an empty list |
| `GET /api/inventory/{sku}` | order-service with **its own** token (flow 2), or Postman | No token or a bad one → **401**. Valid token without `inventory:read` → **403 insufficient_scope**. Otherwise → **200** with stock |

- **Calls it makes:** only `GET 9000/.well-known/openid-configuration` and `GET 9000/oauth2/jwks`, once, and the keys are cached after that. It **never** calls `/oauth2/token`, because it never needs a token of its own.

════════════════════════════════════════════════════════════════════════

**4. Resource owner: clerk**

- Defined in auth-server's YAML (`spring.security.user`).
- Types the password **only** on `http://localhost:9000/login`. order-service never sees it.
- On the consent page clerk decides **which scopes** order-web gets (`profile`, `inventory:read`). Leave `inventory:read` unticked, and order-service can't read clerk's reservations (step 12).
- Owns the **resource**: the reservations at `inventory-service /api/inventory/my-reservations`.
- **In flow 2 there's no human.** order-service is its own resource owner, which is why that token's `sub` is `order-service`.

════════════════════════════════════════════════════════════════════════

**Roles per flow**

| Role | Flow 1: `GET 8082/me` → `GET 8082/api/orders/my-reservations` (user) | Flow 2: `GET 8082/api/orders/stock/SKU-1001` (service-to-service) |
|---|---|---|
| Resource owner | clerk | order-service itself |
| Client | order-service, as `order-web` | order-service, as `order-service` |
| Authorization server | auth-server `:9000` | auth-server `:9000` |
| Resource server | inventory-service `:8083`, `/api/inventory/my-reservations` | inventory-service `:8083`, `/api/inventory/{sku}` |
| Token sent to the resource server | **clerk's** access token (`sub=clerk`) | **order-service's** access token (`sub=order-service`) |
| Grant | `authorization_code` + PKCE | `client_credentials` |
| Token request | `POST 9000/oauth2/token` with `code` + `code_verifier` | `POST 9000/oauth2/token` with `grant_type=client_credentials` |

════════════════════════════════════════════════════════════════════════

**Where the roles show up inside the tokens**

- **ID token** from flow 1 (shown at `GET 8082/me`):
  ```json
  {
    "iss": "http://localhost:9000",   // authorization server
    "sub": "clerk",                   // resource owner
    "aud": ["order-web"],             // the client this ID token is for
    "azp": "order-web",               // the client that requested it
    "nonce": "..."                    // ties the token to this login
  }
  ```

- **Access token** from flow 1 (what order-service sends to `/api/inventory/my-reservations`):
  ```json
  {
    "iss": "http://localhost:9000",                  // authorization server
    "sub": "clerk",                                  // resource owner: inventory-service returns clerk's data
    "aud": "order-web",                              // the client that requested it
    "scope": ["openid", "profile", "inventory:read"] // what clerk consented to
  }
  ```

- **Access token** from flow 2 (Postman, step 7; paste it into any JWT decoder to see this):
  ```json
  {
    "iss": "http://localhost:9000",   // authorization server
    "sub": "order-service",           // resource owner = the service itself
    "aud": "order-service",           // Spring Authorization Server puts the client ID here by default
    "scope": ["inventory:read"]       // what the resource server (inventory-service) checks
  }
  ```
- Ideally `aud` would name the **resource server** (`inventory-service`). Spring Authorization Server uses the client ID by default, and you change it with an `OAuth2TokenCustomizer` bean. That's why inventory-service checks **scope** here, not audience.

════════════════════════════════════════════════════════════════════════

## File-by-file explanation

**Root: `samples/oauth2-grants/`**

| File | What it does |
|---|---|
| **`pom.xml`** | Parent project. Sets Spring Boot **4.1.2** and Java **25**, and lists the three modules, so IntelliJ imports all three apps as one project. Has no code |
| **`README.md`** | This file |

════════════════════════════════════════════════════════════════════════

**auth-server (`:9000`): the authorization server**

- **In one line:** a full OAuth2/OIDC server **with no Java code of its own**. The starter builds it, and the YAML configures it.

| File | What it does |
|---|---|
| **`pom.xml`** | `spring-boot-starter-webmvc` + **`spring-boot-starter-security-oauth2-authorization-server`**. That starter alone gives you the `/oauth2/authorize`, `/oauth2/token`, `/oauth2/jwks` and `/.well-known/openid-configuration` endpoints, a login page, a consent page and an RSA key pair made in memory at startup |
| **`AuthServerApplication.java`** | Just `main` |
| **`application.yaml`** | **This file *is* the auth server.** It defines the user and both clients (see the next table) |

**`auth-server/application.yaml`: setting by setting**

| Setting | What it means | What you'd see if it were wrong |
|---|---|---|
| `spring.security.user.name/password: clerk / clerk-pass` | The one user who can log in. This is the **resource owner** | Login page says "Bad credentials" |
| `issuer: http://localhost:9000` | Written into every token's `iss` claim. The other apps use it to find this server | Tokens rejected by inventory-service (`iss` mismatch) |
| **Client `order-web`** | The web login client (flow 1) | |
| → `authorization-grant-types: authorization_code, refresh_token` | May use the login-redirect flow, and the refresh token to renew clerk's access token after 5 minutes without a new login | `unauthorized_client` for any other grant |
| → `redirect-uris: http://localhost:8082/login/oauth2/code/shoplite` | The **only** address a code may be sent to | Changed `redirect_uri` → error page, no code issued |
| → `scopes: openid, profile, inventory:read` | May ask for an ID token, profile data, and **read access to the user's inventory data**. clerk must still agree to each one on the consent page | `invalid_scope` if it asks for more |
| → **`require-proof-key: true`** | Every code request **must** use PKCE | No `code_challenge` → `invalid_request` (Steps & Verify, step 10) |
| → `require-authorization-consent: true` | Shows the consent page | Without it, no consent page appears |
| **Client `order-service`** | The service-to-service client (flow 2) | |
| → `authorization-grant-types: client_credentials` | Gets tokens with just its ID and secret, with no user | |
| → `scopes: inventory:read` | The **only** permission it can get | Asking for another scope → `invalid_scope` |
| `client-secret: "{noop}..."` | `{noop}` = stored as plain text. Fine for a sample; real servers store `{bcrypt}...` | |
| `logging ... FilterChainProxy: DEBUG` | Prints `Securing POST /oauth2/token` for each request, so you can see token requests | |

════════════════════════════════════════════════════════════════════════

**inventory-service (`:8083`): the resource server**

- **In one line:** an API that **only checks tokens**. It never issues tokens and never asks for one.

| File | What it does |
|---|---|
| **`pom.xml`** | `spring-boot-starter-webmvc` + **`spring-boot-starter-security-oauth2-resource-server`**, the same starter ShopLite uses |
| **`application.yaml`** | Only `server.port: 8083` and **`issuer-uri: http://localhost:9000`**. From the issuer, Spring finds `jwks_uri` and downloads the public key on the first request, so there's no `public.pem` file like in ShopLite |
| **`InventoryServiceApplication.java`** | Just `main` |
| **`SecurityConfig.java`** | The token rules (next table) |
| **`InventoryController.java`** | The two endpoints (table after that) |

**`SecurityConfig.java`: line by line**

| Line | What it does |
|---|---|
| `oauth2ResourceServer(oauth2 -> oauth2.jwt(...))` | Every request needs a valid `Authorization: Bearer <JWT>`. Signature, `iss` and `exp` are checked. If not → **401** |
| `.requestMatchers(GET, "/api/inventory/**").hasAuthority("SCOPE_inventory:read")` | Spring turns each value of the token's `scope` claim into an authority with the **`SCOPE_`** prefix. Without `inventory:read` → **403 insufficient_scope** (steps 11 and 12). The `/**` covers both endpoints |
| `sessionCreationPolicy(STATELESS)` + `csrf.disable()` | A pure API: no session, no cookies, so CSRF can't happen |

**`InventoryController.java`**

| Code | What it does |
|---|---|
| `@AuthenticationPrincipal Jwt jwt` | Gives each method the **already verified** token |
| **`GET /my-reservations`** (flow 1) | The **resource owner's own data**. `owner = jwt.getSubject()` picks whose reservations to return from `RESERVATIONS_BY_USER`. The user comes from the **token**, never from the URL, so nobody can ask for someone else's data |
| `client = azp`, or else the first `aud` | Shows **which client** is acting for the user (`order-web`) |
| `log.info("Reservations for ...")` | The log line you check in step 5 |
| **`GET /{sku}`** (flow 2) | Public catalog data: stock from a small in-memory map (`SKU-1001` = 42, `SKU-1002` = 0) |
| `calledBy = jwt.getSubject()` | Shows **who** called. With Client Credentials, `sub` is the **client** (`order-service`), not a user |
| `log.info("Stock check for ...")` | The log line you check in steps 6 and 8 |

════════════════════════════════════════════════════════════════════════

**order-service (`:8082`): the client**

- **In one line:** the app that **gets tokens and uses them**. It does both grants: it logs clerk in and reads clerk's data with clerk's token (flow 1), and it calls inventory-service as itself (flow 2).

| File | What it does |
|---|---|
| **`pom.xml`** | `spring-boot-starter-webmvc` + **`spring-boot-starter-security-oauth2-client`** (login + token fetching) + `spring-boot-starter-restclient` (for `RestClient.Builder`) |
| **`application.yaml`** | The two client registrations and the session cookie name (next table) |
| **`OrderServiceApplication.java`** | Just `main` |
| **`SecurityConfig.java`** | User login with PKCE (flow 1) |
| **`InventoryClientConfig.java`** | Two `RestClient`s that add tokens by themselves: one sends **clerk's** token (flow 1), one sends **the service's** token (flow 2) |
| **`InventoryClient.java`** | Small wrapper: `myReservations()` uses the user client, `stock(sku)` uses the service client. The records mirror inventory-service's JSON |
| **`OrderController.java`** | The three endpoints you open in the browser |

**`order-service/application.yaml`: setting by setting**

| Setting | What it means |
|---|---|
| **Registration `shoplite`** | Flow 1, user login |
| → `client-id: order-web`, `client-secret: order-web-secret` | Must match the `order-web` client in auth-server's YAML |
| → `authorization-grant-type: authorization_code` | Login through the browser redirect |
| → `redirect-uri: "{baseUrl}/login/oauth2/code/{registrationId}"` | Becomes `http://localhost:8082/login/oauth2/code/shoplite`. Must match auth-server's `redirect-uris` **exactly** |
| → `scope: openid, profile, inventory:read` | Asks for an ID token, profile, and permission to read clerk's inventory data. These show up as checkboxes on the consent page |
| **Registration `inventory`** | Flow 2, service-to-service |
| → `client-id: order-service`, `client-secret: order-service-secret` | Must match the `order-service` client in auth-server's YAML |
| → `authorization-grant-type: client_credentials`, `scope: inventory:read` | Token for the service itself, with only the stock-read permission |
| `provider.shoplite-auth.issuer-uri: http://localhost:9000` | Both registrations use this auth server. Read **at startup**, which is why auth-server must run first |
| **`server.servlet.session.cookie.name: ORDER_SESSION`** | Browsers **ignore the port** for cookies. If both apps used `JSESSIONID` on `localhost`, logging in on `:9000` would overwrite order-service's session, the saved `state` would be lost, and login would fail with `authorization_request_not_found` |
| `inventory.base-url: http://localhost:8083` | Where inventory-service lives, read by `InventoryClientConfig` |
| `logging ... DefaultRedirectStrategy: DEBUG` | Logs the redirect to `/oauth2/authorize`, so you can see `code_challenge` (step 3) |

**`SecurityConfig.java`: line by line**

| Line | What it does |
|---|---|
| `anyRequest().authenticated()` | Every page needs a login |
| `.oauth2Login(...)` | "Login" means the OAuth2 redirect flow: a request without login → `/oauth2/authorization/shoplite` → auth-server. There's only one login registration, so Spring skips its "choose a provider" page |
| `new DefaultOAuth2AuthorizationRequestResolver(...)` | The class that builds the `/oauth2/authorize` URL (client_id, scope, state, nonce, redirect_uri) |
| **`.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce())`** | Adds **PKCE**: creates a random `code_verifier`, saves it in the session, and puts its SHA-256 hash (`code_challenge`, `S256`) in the URL. Later it sends the original verifier to `/oauth2/token` |
| Why set PKCE explicitly? | order-web is a **confidential** client (it has a secret). Depending on the version, Spring may only add PKCE automatically for **public** clients, so it's turned on explicitly here |

**`InventoryClientConfig.java`: bean by bean**

| Bean | What it does |
|---|---|
| **`authorizedClientManager`** | The object that **finds, renews or fetches** tokens. `AuthorizedClientServiceOAuth2AuthorizedClientManager` keeps tokens in app memory (`OAuth2AuthorizedClientService`), stored per **registration + user name**. That's also where `oauth2Login` saved clerk's tokens at login |
| → `.authorizationCode()` | For `shoplite`: the user token already exists from login, so it's just looked up. If it's missing, the user has to log in again |
| → `.refreshToken()` | For `shoplite`: when clerk's access token expires (5 min), it calls `POST /oauth2/token` with `grant_type=refresh_token`, so clerk doesn't have to log in again |
| → `.clientCredentials()` | For `inventory`: fetches the service's own token whenever none is cached or it has expired |
| **`userInventoryRestClient`** | `RestClient` for `http://localhost:8083` with an interceptor for registration **`shoplite`**, so it sends **the logged-in user's** token (flow 1) |
| **`serviceInventoryRestClient`** | Same, but for registration **`inventory`**, so it sends **order-service's own** token (flow 2) |
| `builder.clone()` | Each `RestClient` gets its own copy of the builder, so the two interceptors don't end up on the same client |

- **What the interceptor does before every call:**
  1. Works out the registration (`setClientRegistrationIdResolver`: `shoplite` or `inventory`) and the current user (from the `SecurityContext`, which is clerk here).
  2. Asks the manager for that token: **stored** (user token from login), **refreshed** (expired user token), or **fetched** (`grant_type=client_credentials`).
  3. Adds the header `Authorization: Bearer <token>`.
- That's why reloading in step 6 shows **no** new token request on auth-server.

**`OrderController.java`: endpoint by endpoint**

| Endpoint | Parameter | What it shows |
|---|---|---|
| **`GET /me`** (flow 1) | `@AuthenticationPrincipal OidcUser user` | The logged-in user, built from the **ID token**: `getIdToken().getClaims()` shows `aud = order-web`, `nonce`, `auth_time` |
| | `@RegisteredOAuth2AuthorizedClient("shoplite") OAuth2AuthorizedClient` | The **access token** Spring got for clerk: its scopes and expiry |
| **`GET /api/orders/my-reservations`** (flow 1) | (none: the user comes from the session) | Calls `inventoryClient.myReservations()`, which sends **clerk's** access token to inventory-service and returns **clerk's** reservations. This is where the client actually **uses** the user's permission |
| **`GET /api/orders/stock/{sku}`** (flow 2) | `@PathVariable sku` | Calls inventory-service through `InventoryClient` with **the service's own** token. clerk is logged in to order-service, but inventory-service only ever sees `order-service` |

════════════════════════════════════════════════════════════════════════

## Who calls what, in order

- Every call below is one of two kinds:
  - **Browser redirect** 🔀: a server answers `302 Found` with a `Location` header, and the **browser** goes to that URL. Everything sent this way can be seen by the user and by browser extensions, so **no secrets or tokens** travel like this.
  - **Back channel** 🔒: one **server** calls another server directly over HTTP. The browser never sees these calls, so this is where **secrets and tokens** travel.

════════════════════════════════════════════════════════════════════════

**Part 0: Startup**

| # | Who → whom | Request | Why |
|---|---|---|---|
| 0.1 | auth-server | (no call) | Starts and creates its RSA key pair in memory |
| 0.2 | order-service → auth-server 🔒 | `GET http://localhost:9000/.well-known/openid-configuration` | Learns where `/oauth2/authorize`, `/oauth2/token` and `/oauth2/jwks` are. This is why **auth-server must start first** |
| 0.3 | inventory-service | (no call) | Starts. It will fetch keys later, when the first token arrives |

════════════════════════════════════════════════════════════════════════

**Part 1: User login, Authorization Code + PKCE** (you open `http://localhost:8082/me`, then `http://localhost:8082/api/orders/my-reservations`)

- **Goal:** order-service wants to read **clerk's reservations** from inventory-service. It needs a token **from clerk**, but clerk's password must only ever be typed on auth-server.
- Steps 1.1–1.11 **get** the token (login). Steps 1.12–1.17 **use** it on the resource server.

| # | Who → whom | Request | What happens |
|---|---|---|---|
| 1.1 | Browser → order-service | `GET http://localhost:8082/me` | You're not logged in to order-service, so it answers 🔀 *go to `/oauth2/authorization/shoplite`* |
| 1.2 | Browser → order-service | `GET http://localhost:8082/oauth2/authorization/shoplite` | order-service creates three random values and **saves them in your session** (`ORDER_SESSION` cookie): `state`, `nonce` and the PKCE `code_verifier`. It answers 🔀 *go to auth-server*, with the **hash** of the verifier (`code_challenge`) in the URL |
| 1.3 | Browser → auth-server | `GET http://localhost:9000/oauth2/authorize?response_type=code&client_id=order-web&redirect_uri=...&state=...&code_challenge=...` | auth-server checks that `client_id` and `redirect_uri` match its list and that `code_challenge` is present. You're not logged in **here** either, so it answers 🔀 *go to `/login`* |
| 1.4 | Browser → auth-server | `GET /login`, then `POST /login` (clerk / clerk-pass) | clerk types the password. auth-server checks it and sends you back to `/oauth2/authorize` |
| 1.5 | Browser → auth-server | Consent page, then `POST /oauth2/authorize` | clerk ticks `profile` and `inventory:read` and clicks **Submit Consent**. This is the resource owner **giving permission** |
| 1.6 | auth-server → browser | 🔀 `http://localhost:8082/login/oauth2/code/shoplite?code=XYZ&state=...` | auth-server creates a **one-time code**, remembers the `code_challenge` it belongs to, and sends the browser back to order-service's callback |
| 1.7 | Browser → order-service | `GET /login/oauth2/code/shoplite?code=XYZ&state=...` | order-service checks that `state` equals the one in your session, so a forged callback is refused |
| 1.8 | order-service → auth-server 🔒 | `POST http://localhost:9000/oauth2/token` with `code=XYZ`, `code_verifier`, and Basic auth `order-web:order-web-secret` | auth-server hashes the verifier and compares it with the saved `code_challenge` (**PKCE check**). It also checks the client secret, then returns the **access token, ID token and refresh token** |
| 1.9 | order-service → auth-server 🔒 | `GET http://localhost:9000/oauth2/jwks` | Downloads the public key and verifies the **ID token** signature. It also checks the `nonce` |
| 1.10 | order-service → browser | 🔀 *go to `/me`* | clerk is now logged in to order-service. The tokens are stored in order-service's memory under (`shoplite`, `clerk`) |
| 1.11 | Browser → order-service | `GET http://localhost:8082/me` | Returns clerk's ID-token claims and access-token scopes |
| 1.12 | Browser → order-service | `GET http://localhost:8082/api/orders/my-reservations` | Allowed, because clerk is logged in. `OrderController` calls `InventoryClient.myReservations()` |
| 1.13 | order-service (no call) | | The interceptor on `userInventoryRestClient` asks the manager for the `shoplite` token of user `clerk` and finds the one stored at 1.8. **Only if it has expired:** 🔒 `POST 9000/oauth2/token` with `grant_type=refresh_token` to get a new one |
| 1.14 | order-service → inventory-service 🔒 | `GET http://localhost:8083/api/inventory/my-reservations` with header `Authorization: Bearer <clerk's access token>` | The client presents the **user's** permission to the resource server |
| 1.15 | inventory-service → auth-server 🔒 | `GET http://localhost:9000/.well-known/openid-configuration`, then `GET http://localhost:9000/oauth2/jwks` | **Only for the first token it ever sees.** Downloads the public key, then caches it |
| 1.16 | inventory-service (no call) | | Checks **locally**: signature, `iss`, `exp` and scope `inventory:read`. Reads `sub = clerk` from the token and returns **clerk's** reservations |
| 1.17 | order-service → browser | Response of 1.12 | `{"owner":"clerk","client":"order-web",...,"reservations":[...]}` |

- **What the browser saw:** only the `code` and the `code_challenge` hash. **What it never saw:** the tokens, the client secret and the `code_verifier`.
- **What inventory-service saw:** only clerk's access token. It never saw clerk's password and never talked to clerk.

════════════════════════════════════════════════════════════════════════

**Part 2: Service-to-service, Client Credentials** (you open `http://localhost:8082/api/orders/stock/SKU-1001`)

- **Goal:** order-service calls inventory-service **as itself**. clerk's tokens are not used at all.

| # | Who → whom | Request | What happens |
|---|---|---|---|
| 2.1 | Browser → order-service | `GET http://localhost:8082/api/orders/stock/SKU-1001` | You're logged in from Part 1, so the request is allowed. `OrderController` calls `InventoryClient.stock("SKU-1001")` |
| 2.2 | order-service → auth-server 🔒 | `POST http://localhost:9000/oauth2/token` with `grant_type=client_credentials&scope=inventory:read`, and Basic auth `order-service:order-service-secret` | **Only if no valid token is cached.** auth-server checks the secret and returns an access token with `sub=order-service` and `scope=[inventory:read]`. The interceptor caches it |
| 2.3 | order-service → inventory-service 🔒 | `GET http://localhost:8083/api/inventory/SKU-1001` with header `Authorization: Bearer <token>` | `OAuth2ClientHttpRequestInterceptor` added the header automatically |
| 2.4 | inventory-service → auth-server 🔒 | `GET http://localhost:9000/.well-known/openid-configuration`, then `GET http://localhost:9000/oauth2/jwks` | **Only if the keys aren't cached yet.** If you did Part 1 first, they were already fetched at 1.15, so this step is skipped |
| 2.5 | inventory-service (no call) | | Checks **locally**: the signature with the cached key, `iss = http://localhost:9000`, `exp` not passed, and the scope `inventory:read` present. Then returns `{"sku":"SKU-1001","available":42,"calledBy":"order-service",...}` |
| 2.6 | order-service → browser | Response of 2.1 | Passes the stock JSON back to you |

- **The second time you open the URL**, only 2.1 → 2.3 → 2.5 → 2.6 happen. The token (2.2) and the public key (2.4) are cached, so **auth-server isn't contacted at all**. That's why the auth-server console shows no new `POST /oauth2/token` when you reload.

════════════════════════════════════════════════════════════════════════

**Summary: who talks to whom**

| App | Calls | Is called by |
|---|---|---|
| **Browser** | order-service; auth-server (only the login and consent pages) | (nobody) |
| **order-service** `:8082` | auth-server (`/oauth2/token`, `/oauth2/jwks`, discovery); inventory-service (with clerk's token for `/my-reservations`, with its own token for `/{sku}`) | Browser |
| **inventory-service** `:8083` | auth-server (discovery and `/oauth2/jwks` only, never `/oauth2/token`) | order-service |
| **auth-server** `:9000` | **nobody** | Browser, order-service, inventory-service |

════════════════════════════════════════════════════════════════════════

## How order-service attaches clerk's token (steps 1.12–1.14 up close)

- `InventoryClient.myReservations()` never touches a token, yet the request to inventory-service carries `Authorization: Bearer <clerk's token>`. This section shows how.

════════════════════════════════════════════════════════════════════════

**Where order-service keeps things**

| What | Where | Key |
|---|---|---|
| "This is clerk" (`SecurityContext` with an `OidcUser`) | `HttpSession` | the `ORDER_SESSION` cookie ID |
| clerk's access token and refresh token (`OAuth2AuthorizedClient`) | `InMemoryOAuth2AuthorizedClientService`, a map Boot creates automatically | (`shoplite`, `clerk`) |

- At login (step 1.10), `OAuth2LoginAuthenticationFilter` saves both: clerk into the **session**, and the tokens into the **map**.
- The browser only holds the **random session ID** in the `ORDER_SESSION` cookie. It never sees clerk's tokens.

════════════════════════════════════════════════════════════════════════

**What happens on `GET http://localhost:8082/api/orders/my-reservations`**

| # | Who | What happens |
|---|---|---|
| 1 | Spring Security | The browser sends `Cookie: ORDER_SESSION=8F3A...`. Spring Security loads the session and puts clerk's `Authentication` into the **`SecurityContextHolder`**, a per-request holder that any code on this thread can read |
| 2 | `OrderController` → `InventoryClient` | `myReservations()` uses **`userInventoryRestClient`**. No token code here |
| 3 | `OAuth2ClientHttpRequestInterceptor` | Runs **before** the HTTP call leaves. It knows the **registration** is `"shoplite"` (set by `setClientRegistrationIdResolver(request -> "shoplite")`) and reads the **user** `clerk` from the `SecurityContextHolder` |
| 4 | `OAuth2AuthorizedClientManager` | The interceptor asks the manager to authorize (`shoplite`, `clerk`). The manager looks in the map under that key and finds the access token saved at login. **If it has expired** (after 5 minutes), the `.refreshToken()` provider calls 🔒 `POST http://localhost:9000/oauth2/token` with `grant_type=refresh_token`, gets a new token and saves it back, with no new login |
| 5 | Interceptor | Adds `Authorization: Bearer eyJ...` to the request to `http://localhost:8083/api/inventory/my-reservations` |
| 6 | inventory-service | `BearerTokenAuthenticationFilter` verifies the signature with auth-server's JWKS, reads `sub = clerk` and `azp = order-web`, and returns clerk's reservations. Its console logs `Reservations for 'clerk' requested by client 'order-web'` |

════════════════════════════════════════════════════════════════════════

**Analogy**

- The **session** is your **visitor badge**: it says who you are.
- The **token map** is a **key cabinet** at reception.
- The **interceptor** is the receptionist. When you need the inventory room, they check your badge (clerk), take **clerk's key** from the cabinet (`shoplite` + `clerk`), and open the door for you. Your code never handles the key.

════════════════════════════════════════════════════════════════════════

**Flow 1 vs flow 2 in the interceptor**

| | `userInventoryRestClient` (flow 1) | `serviceInventoryRestClient` (flow 2) |
|---|---|---|
| Registration | `shoplite` (Authorization Code) | `inventory` (Client Credentials) |
| Whose token | **clerk's**, saved at login | **order-service's own**, fetched on demand |
| Depends on logged-in user? | Yes, the key is (`shoplite`, `clerk`) | No |
| Token `sub` seen by inventory-service | `clerk` | `order-service` |

- **Production note:** the in-memory map is lost on restart and isn't shared between instances. Real apps use **`JdbcOAuth2AuthorizedClientService`** so the tokens live in a database table.
