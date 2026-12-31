# Spring Data JPA — Notes

## JPA 1 — JDBC vs JPA vs Hibernate vs Spring Data JPA

**Answer:**
- They are **layers stacked on top of each other**, not competitors.
  - **JDBC** is the lowest layer: the standard Java API for talking to a database, where I write the SQL myself and map every `ResultSet` row to an object by hand.

- **JPA** (Jakarta Persistence) is a **specification**:
  - Just interfaces and annotations like `@Entity` and `EntityManager` that describe how objects map to tables.
  - **Hibernate** is the most popular **implementation** of that spec: it generates the SQL and runs it over JDBC.

- **Spring Data JPA** sits on top of JPA.
  - I only declare a **repository interface**, and Spring generates the implementation at runtime, so CRUD, paging and simple queries need no code.
  - Underneath it's still Spring Data → JPA → Hibernate → JDBC → database.

**Key points:**
- **JDBC** gives **full control** over the SQL but has the most boilerplate: connections, statements, row mapping and checked `SQLException`s.
  - Spring's **`JdbcClient`** (Spring 6.1+) removes the connection and exception plumbing, but I still write the SQL and map rows myself.
```java
long count = jdbcClient.sql("SELECT count(*) FROM products")
        .query(Long.class)
        .single();
```

- **ORM** means **Object-Relational Mapping**:
  - A class maps to a table, an object maps to a row, and a field maps to a column.
  - With JPA I describe that mapping once with annotations, and the provider writes the `INSERT`/`UPDATE`/`SELECT` for me.
```java
@Entity
@Table(name = "products")
public class Product {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
}
```

- **JPA is the spec, Hibernate is the provider**.
  - My code imports only `jakarta.persistence.*` and uses the **`EntityManager`**, and Hibernate does the actual work behind it.
  - Spring Boot picks **Hibernate by default** when I add the JPA starter.
```java
Product p = entityManager.find(Product.class, 1L);
```

- **Spring Data JPA** turns an interface into a working **repository bean**.
  - `JpaRepository` gives `save`, `findById`, `findAll`, paging and sorting, and **derived queries** are generated from the method name.
```java
public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findByNameContainingIgnoreCase(String name);
}
```

- **Spring Boot wires the whole stack**:
  - `spring-boot-starter-data-jpa` brings Hibernate, the **HikariCP** connection pool and Spring JDBC.
  - I only set the **datasource** properties, and Boot creates the `DataSource`, `EntityManagerFactory` and transaction manager.
```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/shoplite
    username: shoplite
    password: shoplite
```

- **What changed**:
  - Since **Spring Boot 3**, JPA lives in the **`jakarta.persistence`** package instead of `javax.persistence`, because Java EE moved to the Eclipse Foundation as **Jakarta EE**.
  - Old tutorials with `javax.persistence` imports don't compile on Boot 3+.

**Follow-ups:**

### Q: When would you use plain JDBC (JdbcClient) instead of JPA?
- For **reports, aggregates and complex SQL** (window functions, CTEs) where an entity model doesn't fit, and for **bulk operations** where loading entities one by one is too slow.

- Both can live in the **same app**: they share the same `DataSource` and the same **`@Transactional` transaction**, so I use JPA for the domain model and `JdbcClient` for the heavy read queries.

---

### Q: Can you swap Hibernate for another JPA provider?
- In theory yes, because code written against the JPA spec runs on any provider, such as **EclipseLink**.
  - In practice it's rare, because most real projects use some **Hibernate-specific features** (like `@BatchSize` or Hibernate properties).

---

### Q: Is Spring Data JPA an ORM?
- No.
  - Spring Data JPA does **no mapping itself**: it's a **repository abstraction** that generates query code and delegates everything to JPA, which means to Hibernate.

- There's also **Spring Data JDBC**, a lighter option that maps aggregates straight to tables over JDBC, with **no lazy loading** and **no persistence context**.
  - It's simpler and more predictable, but has fewer features than JPA.

## JPA 2 — Entity states (transient, managed, detached, removed)

**Answer:**
- An entity is always in one of **four states**, depending on its relationship with the **persistence context**, which is the set of entities Hibernate is currently tracking for one transaction.
  - **Transient** means it's a plain new object that Hibernate doesn't know about, and **managed** means it's tracked, so any change I make is saved automatically at flush.

- **Detached** means it was managed, but the persistence context has closed, so it still has an id but changes are **no longer tracked**.
  - **Removed** means I called `remove()` on a managed entity, and Hibernate will run the `DELETE` at flush or commit.

- In a Spring app, the persistence context lives as long as the **transaction**.
  - Entities I load inside a `@Transactional` method are managed, and once the method returns they become **detached**.

**Key points:**
- **Transient → managed**:
  - Calling `persist()` (or Spring Data's `save()` on a new entity) makes a new object managed.
  - With `IDENTITY` ids the `INSERT` runs immediately, because the database has to generate the id.
```java
Product p = new Product("Keyboard", price); // transient: no id, not tracked
productRepository.save(p);                  // managed: id assigned
```

- **Loading also gives managed entities**:
  - Anything returned by `find()`, `findById()` or a query is managed for the rest of the transaction.
  - Changing it is enough; at commit **dirty checking** spots the change and runs the `UPDATE` without a `save()` call.
```java
@Transactional
public void reprice(Long id, BigDecimal price) {
    Product p = productRepository.findById(id).orElseThrow(); // managed
    p.update(p.getName(), price);                             // UPDATE at commit
}
```

- **Managed → detached** happens when the transaction ends, or on `entityManager.detach(p)` or `clear()`.
  - A detached entity keeps its data and id, but changing it does **nothing in the database**, and touching a lazy relationship throws `LazyInitializationException`.

- **Detached → managed again** happens with **`merge()`**:
  - It copies the detached object's state onto a managed instance and **returns that managed copy**.
  - The object I passed in stays detached, so I must use the returned one.
```java
Product managed = entityManager.merge(detachedProduct);
```

- **Managed → removed**:
  - `remove()` only works on a **managed** entity.
  - That's why Spring Data's `deleteById()` first loads the entity and then removes it, and the `DELETE` is sent at flush or commit.

- **Lifecycle callbacks** let me hook into these transitions: `@PrePersist`, `@PostPersist`, `@PostLoad`, `@PreUpdate`, `@PostUpdate`, `@PreRemove`, `@PostRemove`.
  - I put them on the entity or in a separate class registered with `@EntityListeners`.
```java
@Entity
@EntityListeners(ProductLifecycleListener.class)
public class Product { ... }
```

**Follow-ups:**

### Q: What happens if you change a detached entity?
- Nothing reaches the database, because no persistence context is tracking it.
  - The change only lives in that Java object.

- To save it, I either **load the entity inside a transaction and change the managed copy** (preferred in services), or call `merge()` with the detached object.

---

### Q: Can you call persist() on a detached entity?
- No.
  - Hibernate sees it already has an id and throws **"detached entity passed to persist"** (`PersistentObjectException`, or `EntityExistsException` in plain JPA).
  - `persist()` is only for new, transient objects; detached ones need `merge()`.

---

### Q: How does an entity become detached in a typical Spring Boot app?
- Most often the **`@Transactional` service method returns**, and the entity is passed to the controller after the persistence context has closed.
  - That's normal, and it's why services should return **DTOs** or have everything they need already loaded.

- It also happens on `entityManager.clear()` or `detach()`, and when an entity is **serialized**, for example cached or stored in an HTTP session.

## JPA 3 — Persistence context and dirty checking

**Answer:**
- The **persistence context** is the set of **managed entities** that one `EntityManager` is tracking, each stored by its type and id.
  - In Spring there's **one per transaction**: it opens when the `@Transactional` method starts and closes when it ends.

- It works as a **first-level cache**: if I load the same row twice in one transaction, Hibernate runs the SQL once and gives me **the same Java object** both times.
  - This is also called the **identity guarantee**.

- **Dirty checking** is how changes get saved without calling `save()`.
  - When Hibernate loads an entity, it keeps a **snapshot** of its original values, and at **flush** it compares every managed entity with its snapshot and runs an `UPDATE` only for the ones that changed.

**Key points:**
- **Same row, same object**:
  - `findById` checks the persistence context first and only queries the database on a miss.
  - Inside one transaction, two lookups of the same id give one `SELECT` and identical instances.
```java
@Transactional
void check(Long id) {
    Product a = productRepository.findById(id).orElseThrow(); // SELECT
    Product b = productRepository.findById(id).orElseThrow(); // no SQL
    assert a == b;
}
```

- **Transaction-scoped**:
  - Spring injects a **shared `EntityManager` proxy** that connects to the persistence context of the current transaction.
  - Without a transaction, every repository call gets its own short-lived context, so entities come back already detached.

- **Dirty checking replaces `save()` for updates**:
  - I load a managed entity, change it, and the `UPDATE` happens at commit.
  - Calling `save()` on an already managed entity does nothing extra.
```java
@Transactional
public void changePrice(Long id, BigDecimal price) {
    productRepository.findById(id).orElseThrow().changePrice(price); // UPDATE at commit
}
```

- **Only changed entities are written**:
  - If the new value equals the snapshot, no SQL runs.
  - By default Hibernate updates **all columns** of a changed entity, so the statement can be reused; **`@DynamicUpdate`** makes it update only the changed columns.

- **All changes are written at flush, in one transaction**:
  - If anything throws before commit, the transaction rolls back and **none** of the changes reach the database.
  - That makes a multi-entity update all-or-nothing for free.

- **Dirty checking has a cost**:
  - Snapshots double the memory per entity, and flush compares every managed entity.
  - For read-only work, use **`@Transactional(readOnly = true)`** so Hibernate skips snapshots.
  - In big batch loops, `flush()` and `clear()` regularly so the context doesn't keep growing.

**Follow-ups:**

### Q: Is the first-level cache shared between transactions or users?
- No.
  - It belongs to **one transaction** and is thrown away at the end, so there's nothing to keep in sync and no stale-data risk between users.

- A cache shared across transactions is the **second-level (L2) cache**, which is optional and must be configured explicitly (JPA 18).

---

### Q: Why was my entity updated even though I never called save()?
- Because it was **managed**: I changed a field inside a transaction, and dirty checking found the change at flush.
  - This surprises people when they "temporarily" change an entity, for example to format a value for a response.

- To avoid it, I don't change entities just to build output.
  - Instead, I map to a **DTO**, or use a read-only transaction.

---

### Q: Does a JPQL query also use the first-level cache?
- Not for the lookup: a query **always runs SQL**, because Hibernate can't know which rows match without asking the database.
  - Only `find()`/`findById()` by id can skip the database.

- But for each row the query returns, Hibernate **reuses the instance already in the context**, so the identity guarantee still holds.
  - It doesn't overwrite that object with the row data, so changes I made earlier in the transaction are not lost.
```java
@Transactional
void demo() {
    Product a = productRepository.findById(1L).orElseThrow(); // SELECT by id
    Product b = productRepository.findById(1L).orElseThrow(); // no SQL: from the context
    List<Product> found = productRepository.findByNameContainingIgnoreCase("key"); // SELECT runs again
    assert a == b && found.get(0) == a; // same instance every time
}
```

- If I changed a managed entity before the query, Hibernate first **auto-flushes** that change to the database, so the query results reflect it (flush modes are JPA 5).

## JPA 4 — persist() vs merge(); what save() really does; getReferenceById vs findById

**Answer:**
- **`persist()`** is for a **new** object: the object I pass in **becomes managed itself**, and the `INSERT` runs at flush (or right away with `IDENTITY` ids).

- **`merge()`** is for a **detached** object.
  - Hibernate loads (or finds) the managed copy of that row, copies my values onto it, and **returns the managed copy**.
  - The object I passed in stays detached, so I must keep using the returned one.

- Spring Data's **`save()`** simply chooses between the two: if the entity **looks new**, it calls `persist()`, otherwise `merge()`.
  - "New" normally means the **id is null**, so entities whose id I assign myself (like a UUID) are treated as existing and get an extra `SELECT`.

- **`findById()`** loads the real entity (from the persistence context or with a `SELECT`) and returns an `Optional`.
  - **`getReferenceById()`** returns a **lazy proxy** that only knows the id, without any SQL, which is ideal for setting a foreign key like `review.setProduct(...)` without loading the product.

**Key points:**
- **persist keeps the instance**:
  - After `persist(p)`, `p` itself is managed and gets its id.
  - Calling it on a detached entity (one with an id) throws "detached entity passed to persist".
```java
Product p = new Product("Keyboard", price);
entityManager.persist(p); // p is now managed
```

- **merge returns a copy**: I must keep working with the **returned** object, because changes to the original after `merge()` are not tracked.
```java
Product managed = entityManager.merge(detached);
managed.changePrice(newPrice);  // tracked
detached.changePrice(newPrice); // ignored
```

- **What `save()` does inside** (`SimpleJpaRepository`, simplified): it returns the managed instance, so always use the return value of `save()`.
```java
public <S extends T> S save(S entity) {
    if (entityInformation.isNew(entity)) {
        entityManager.persist(entity);
        return entity;
    }
    return entityManager.merge(entity);
}
```

- **How "new" is decided**:
  - Normally, an entity is new when its **id is null** (or `0` for a primitive `long`).
  - If the entity has a **`@Version Long version`** field, Spring checks that instead: a null version means new.
  - An entity can also answer the question itself by implementing **`Persistable.isNew()`**.

- **Assigned-id gotcha**:
  - With `@Id UUID id = UUID.randomUUID()`, `save()` sees a non-null id, calls `merge()`, and Hibernate runs a pointless `SELECT` before the `INSERT`.
  - Adding **`@Version private Long version;`** (or `Persistable`) fixes it, so `save()` persists directly.

- **`getReferenceById()` gives a proxy**:
  - No SQL runs until I touch a field other than the id.
  - It replaced the old **`getOne()`/`getById()`**, which are deprecated.
```java
Product product = productRepository.getReferenceById(productId);   // no SELECT
reviewRepository.save(new ProductReview(product, rating, comment)); // INSERT with product_id
```

**Follow-ups:**

### Q: When should you use getReferenceById instead of findById?
- Use **`getReferenceById()`** when I only need the entity **as a foreign key**, for example linking an order item to a product, because it saves a `SELECT`.
  - Use **`findById()`** when I need the data, or need a clean **404** when the row doesn't exist.

- The trade-off: a proxy for a missing id doesn't fail right away.
  - It fails later, either with **`EntityNotFoundException`** when I touch a field, or with a **foreign-key violation** at insert.

---

### Q: What's the difference between save() and saveAndFlush()?
- `save()` only queues the change, and the SQL runs at flush (usually at commit).
  - **`saveAndFlush()`** forces the SQL **immediately**, so database errors like a unique-constraint violation show up on that line instead of at commit.

- I use `saveAndFlush()` only when I need that early error or need the database to have the row before the next step.
  - Otherwise it just adds extra round trips.

---

### Q: Do you need to call save() to update an entity?
- Not if it's **managed**: inside a transaction, dirty checking writes the change at commit (JPA 3).
  - `save()` is needed for **new** entities, and for **detached** ones, where it does a `merge()`.

## JPA 5 — Flush timing and flush modes

**Answer:**
- **Flush** means Hibernate sends its pending `INSERT`, `UPDATE` and `DELETE` statements to the database.
  - It is **not a commit**: the SQL runs inside the open transaction, other transactions still can't see the changes, and a rollback still undoes them.

- With the default flush mode, **AUTO**, Hibernate flushes at **commit**, **before a query** whose results could be affected by pending changes, and when I call **`flush()`** (or `saveAndFlush()`) myself.
  - `IDENTITY` inserts are the exception: they run immediately, because the database has to generate the id.

- The other modes are **COMMIT**, which only flushes at commit, so queries in between can see old data, and Hibernate's **MANUAL**, which only flushes when I call `flush()`.
  - Spring uses MANUAL for **`@Transactional(readOnly = true)`**.

**Key points:**
- **Flush is not commit**:
  - After `flush()` the `UPDATE` has run, but it can still be rolled back.
  - Only **commit** makes it permanent and visible to other transactions.
```java
@Transactional
public void reprice(Long id, BigDecimal price) {
    productRepository.findById(id).orElseThrow().changePrice(price);
    productRepository.flush(); // UPDATE sent now
    throw new IllegalStateException("boom"); // rollback: the UPDATE is undone
}
```

- **AUTO flushes before queries that need it**:
  - Before a JPQL query, Hibernate checks whether any pending change touches the tables the query reads, and flushes first if so.
  - That's why a query in the same transaction always sees my earlier changes.
```java
product.changePrice(new BigDecimal("10.00"));
long cheap = productRepository.countByPriceLessThan(new BigDecimal("20.00"));
// SQL order: UPDATE products ..., then SELECT count(*) ...
```

- **SQL that bypasses Hibernate isn't covered**:
  - A `JdbcClient`/`JdbcTemplate` query runs in the same transaction, but Hibernate doesn't know about it, so **no auto-flush** happens and it reads the **old values**.
  - I call `flush()` before mixing JPA writes with plain JDBC reads.
```java
products.forEach(p -> p.changePrice(newPrice));
productRepository.flush();                 // push the UPDATEs first
ProductCatalogStats stats = statsQuery.catalogStats(); // JdbcClient now sees new prices
```

- **When to flush manually**: to see **database errors early** (a unique or foreign-key violation on that line instead of at commit), before **plain JDBC** or stored procedure calls, and in **batch loops** together with `clear()` to keep memory flat.

- **COMMIT mode** delays every flush to commit.
  - It saves work in long transactions with many queries, but those queries may return **stale** results, so it's rarely used.
```java
entityManager.setFlushMode(FlushModeType.COMMIT);
```

- **readOnly transactions use MANUAL**:
  - Spring also marks the loaded entities read-only, so changes made in a `readOnly = true` method are **silently ignored**.
  - No error and no `UPDATE`, just nothing saved.

**Follow-ups:**

### Q: Does flush() commit the transaction?
- No.
  - Flush only **sends the SQL**: the rows are changed and locked inside my transaction, but nothing is permanent until **commit**, and a rollback still undoes everything.

---

### Q: Why did my JdbcTemplate query not see the entity I just changed?
- Because the change was still **pending in the persistence context**, and plain JDBC queries don't trigger Hibernate's auto-flush.
  - Calling `entityManager.flush()` (or `saveAndFlush()`) before the JDBC query fixes it.

---

### Q: What happens if you change an entity inside a readOnly transaction?
- Nothing reaches the database.
  - The flush mode is **MANUAL** and the entities are loaded **read-only**, so dirty checking skips them.

- That's why a write method in a class marked `@Transactional(readOnly = true)` needs its own plain **`@Transactional`**.

## JPA 6 — Flyway / Liquibase vs ddl-auto

**Answer:**
- **`ddl-auto`** lets Hibernate create or change the schema from the entity classes.
  - That's handy for prototypes and tests, but dangerous in production: **`update`** only adds things (it never renames, drops or moves data), it can't fill existing rows, and there's no history or review of what changed.

- **Flyway** and **Liquibase** are **database migration tools**:
  - I write versioned scripts that live in git next to the code, and the tool applies each one **exactly once, in order**, tracking them in a **history table**.
  - Every environment ends up with the same schema, built the same way, and changes are code-reviewed like any other code.

- The production setup is: migrations **own the schema**, and Hibernate is set to **`ddl-auto: validate`** (or `none`), so it only checks at startup that the entities match the tables.
  - Spring Boot runs the migrations automatically at startup, **before** JPA starts.

**Key points:**
- **`ddl-auto` values**:
  - `none`, `validate`, `update`, `create` (drop and recreate at startup) and `create-drop` (also drop at shutdown).
  - Spring Boot defaults to `create-drop` for embedded databases like H2, and to `none` for real databases.

- **Flyway scripts follow a naming rule**:
  - `V<version>__<description>.sql` in `src/main/resources/db/migration`, with **two underscores**.
  - Flyway sorts them by version and runs the ones the database hasn't seen yet.
```sql
-- V1__create_products.sql
CREATE TABLE products (
    id    BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    name  VARCHAR(100)   NOT NULL,
    price NUMERIC(10, 2) NOT NULL
);
```

- **History table and checksums**:
  - Flyway records every applied script in **`flyway_schema_history`** with a **checksum**.
  - If someone edits an already-applied script, the checksum no longer matches and startup **fails**, so a change always goes into a **new** migration.

- **Hibernate only validates**: with `validate`, a missing table or column stops the app at startup with a clear error, instead of failing later on the first query.
```yaml
spring:
  jpa:
    hibernate:
      ddl-auto: validate
```

- **Migrations can handle existing data**, which `ddl-auto` can't.
  - Adding a `NOT NULL` column to a table that has rows needs a **default** or a backfill step, and in a migration I simply write it.
```sql
-- V3__add_product_stock_quantity.sql
ALTER TABLE products ADD COLUMN stock_quantity INTEGER NOT NULL DEFAULT 0;
```

- **Flyway vs Liquibase**:
  - Flyway uses **plain SQL files** and is simpler.
  - Liquibase uses **changelogs** (XML, YAML or SQL) with database-independent change types, preconditions and built-in **rollback**.
  - I'd pick Flyway for a single database team, and Liquibase when I need to support several databases or want rollback scripts.

- **What changed**:
  - Since Flyway 10, each database needs its own module, like **`flyway-database-postgresql`**.
  - Spring Boot 4 also adds a dedicated **`spring-boot-starter-flyway`**; before that, I added `flyway-core` directly.

**Follow-ups:**

### Q: How do you roll back a bad migration?
- In practice I **roll forward**: I write a new migration that fixes or reverses the change, because production data may already depend on it.
  - Flyway's undo scripts are a paid feature, and Liquibase's rollback still has to be written and tested.

- For zero-downtime deploys, I keep changes **backward compatible** (the **expand/contract** pattern): first add the new column, deploy code that uses it, and only drop the old column in a later release.

---

### Q: How do you introduce Flyway to an existing production database?
- I use a **baseline**: I script the current schema as `V1`, and set `spring.flyway.baseline-on-migrate=true` (with `baseline-version=1`).
  - On the existing database Flyway records V1 as already applied without running it, while new environments run V1 normally.

---

### Q: What happens if a migration fails halfway?
- On **PostgreSQL**, DDL is **transactional**, so the whole script rolls back and the app doesn't start.
  - I fix the script and restart.

- On databases without transactional DDL, like **MySQL**, part of the script may already be applied.
  - I have to clean up by hand and run **`flyway repair`** to remove the failed entry from the history table.

## JPA 7 — ID generation strategies (IDENTITY, SEQUENCE, UUID) and batching impact

**Answer:**
- **IDENTITY** uses the database's **auto-increment column**:
  - It's simple, but the id only exists after the row is inserted.
  - So Hibernate must run each `INSERT` **immediately** to get the id back, which means it **can't batch inserts**.

- **SEQUENCE** uses a database **sequence object**:
  - Hibernate asks for the id **before** inserting, and with **`allocationSize`** (default 50) one call reserves a whole block of ids.
  - Inserts can then wait until flush and go out in **JDBC batches**, so it's the preferred choice on PostgreSQL and Oracle.

- **UUID** ids are created in the application, so they need no database call and are unique everywhere, which is useful for public ids and for several services.
  - They're bigger (16 bytes).
  - Random UUIDs also land at **random places in the index**, which slows inserts, so **time-ordered UUIDs (v7)**, which always grow, are better as primary keys.

**Key points:**
- **IDENTITY inserts right away**:
  - `persist()` itself runs `insert ... returning id`.
  - The SQL can't be queued, so `hibernate.jdbc.batch_size` is **silently ignored** for inserts of that entity.
```java
@Id
@GeneratedValue(strategy = GenerationType.IDENTITY)
private Long id;
```

- **SEQUENCE with a block of ids**:
  - With `allocationSize = 50`, Hibernate calls `nextval` once and then hands out 50 ids from memory (the **pooled optimizer**).
  - The database sequence must use the same **`INCREMENT BY 50`**, or Hibernate refuses to start.
```java
@Id
@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "products_seq")
@SequenceGenerator(name = "products_seq", sequenceName = "products_seq", allocationSize = 50)
private Long id;
```

- **Batching needs configuration too**:
  - Even with SEQUENCE, Hibernate only batches if **`batch_size`** is set.
  - **`order_inserts`** groups inserts for the same table together so the batches stay full.
```yaml
spring:
  jpa:
    properties:
      hibernate:
        jdbc:
          batch_size: 50
        order_inserts: true
```

- **Gaps are normal**:
  - Ids reserved in a block are lost on restart, and a rolled-back insert still uses up its id.
  - Ids are only unique, never continuous, so I never use them as counters or invoice numbers.

- **UUID options**:
  - JPA 3.1 added **`GenerationType.UUID`**, or I can assign `UUID.randomUUID()` myself in the constructor.
  - An assigned id makes `save()` call `merge()` unless there's a `@Version` field (JPA 4).
```java
@Id
@GeneratedValue(strategy = GenerationType.UUID)
private UUID id;
```

- **AUTO and TABLE**:
  - `AUTO` lets Hibernate choose, which is SEQUENCE on PostgreSQL.
  - **What changed**: since Hibernate 6 each entity gets its own `<entity>_seq` sequence instead of one shared `hibernate_sequence`.
  - **`TABLE`** simulates a sequence with a locked table row and is slow, so it should be avoided.

**Follow-ups:**

### Q: What does allocationSize do, and what if it doesn't match the database sequence?
- It's how many ids Hibernate takes per `nextval` call: with 50, inserting 1,000 rows needs about 20 sequence calls instead of 1,000.

- The database sequence must have the **same increment**.
  - If they differ, Hibernate stops at startup with an "increment size mismatch" error.
  - In old versions, a mismatch could even produce **duplicate ids**.

---

### Q: Why do my ids have gaps?
- Because ids are handed out **ahead of time and never given back**: a restart throws away the rest of the reserved block, and a rolled-back transaction still uses up the ids it took.
  - That's by design, because sequences never wait for other transactions.

---

### Q: Should I use UUID or Long as the primary key?
- **Long with a sequence** is smaller, faster to index and easy to read, so it's my default for internal tables.

- **UUID** fits when ids are created outside the database, must be unique across services, or are **exposed publicly**, where a guessable `/orders/42` is a problem.
  - In that case I prefer **UUIDv7**, or keep a Long primary key plus a separate public UUID column.

## JPA 8 — Owning side, mappedBy, bidirectional helper methods; @ManyToMany vs join entity

**Answer:**
- In the database, a relationship is just **one foreign key column** in one table, for example `order_items.order_id`.
  - In Java, a **bidirectional** relationship is **two references**: `item.order` and `order.items`.
  - JPA needs to know which of the two it should read to write that column, and that side is the **owning side**.

- The **owning side** is the one that maps the foreign key, so in a one-to-many relationship it's always the **"many" side**: the `@ManyToOne` with `@JoinColumn`.
  - The other side is the **inverse side**: it's marked with **`mappedBy`** and is only a read-only mirror, so Hibernate **ignores it** when writing the foreign key.

- Java doesn't keep the two references in sync on its own, so I add **helper methods** like `addItem()`/`removeItem()` that set **both sides** at once.
  - That way the objects in memory always match what gets saved.

- **`@ManyToMany`** creates a hidden **join table** with only two foreign keys.
  - That's fine for a pure link like product ↔ tag, but as soon as the link needs its own data (quantity, price, date), I model the join table as a **real entity** with two `@ManyToOne`s, like `OrderItem` between `Order` and `Product`.

**Key points:**
- **Two references in Java, one column in the database**: both arrows below describe the same fact, but only one of them can control `order_items.order_id`.
```text
 Java objects                                Database tables

 +----------------+    items (inverse)       orders          order_items
 |     Order      |---------------------+    +----+          +----+----------+
 | List<OrderItem>|                     |    | id |<---------| id | order_id |  <- the ONE foreign key
 +----------------+                     v    +----+          +----+----------+
         ^              +----------------+
         |              |   OrderItem    |
         +--------------| Order order    |   order (OWNING side: writes order_id)
            order       +----------------+
```

- **The owning side maps the column**:
  - `@ManyToOne` plus `@JoinColumn` says "this field is stored in `order_id`".
  - It's **LAZY** so loading an item doesn't also load its order (JPA 13).
```java
// OrderItem: owning side
@ManyToOne(fetch = FetchType.LAZY, optional = false)
@JoinColumn(name = "order_id", nullable = false)
private Order order;
```

- **The inverse side uses `mappedBy`**:
  - `mappedBy = "order"` names the **field on the other class** that owns the relationship.
  - It means "don't create anything for me, just look at `OrderItem.order`".
```java
// Order: inverse side
@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
private List<OrderItem> items = new ArrayList<>();
```
Without `mappedBy`, Hibernate treats it as a **second, separate** relationship and expects an extra join table (`orders_items`). (Cascade and orphanRemoval are JPA 9.)

- **Only the owning side is saved**: whatever I put in `order.items` is ignored when Hibernate writes the foreign key.
```text
 What the code sets                         Result in the database
 -----------------------------------------  ---------------------------------------
 item.setOrder(order) + order.items.add()   correct (this is what helpers do)
 item.setOrder(order) only                  saved correctly, but order.getItems()
                                            in memory is missing the item
 order.items.add(item) only                 order_id = NULL -> not-null error,
                                            or a silently orphaned row
```

- **Helper methods keep both sides in sync**: the parent owns the operation, and the getter returns a **read-only view**, so nobody can bypass the helpers with `getItems().add(...)`.
```java
public void addItem(OrderItem item) {
    items.add(item);
    item.setOrder(this);
}

public void removeItem(OrderItem item) {
    items.remove(item);
    item.setOrder(null);
}

public List<OrderItem> getItems() {
    return Collections.unmodifiableList(items);
}
```

- **Bidirectional is optional**:
  - A `@ManyToOne` on its own (unidirectional) is the simplest mapping and often enough.
  - I add the `@OneToMany(mappedBy)` side only when I really navigate from parent to children.
  - A unidirectional `@OneToMany` **without** `mappedBy` is the version to avoid: it needs a join table, or extra `UPDATE` statements to set the foreign key.

- **One-to-one follows the same rule**: the side whose table has the foreign key column is the owner with `@JoinColumn`, and the other side uses `mappedBy`.

- **`@ManyToMany` vs a join entity**:
  - `@ManyToMany` hides the join table, so it can't hold extra columns.
  - Promoting the link to an entity gives two simple one-to-many relationships that I fully control.
```text
 @ManyToMany (pure link)                    Join entity (link with data)

 products    product_tags     tags         orders     order_items              products
 +----+     +------------+    +----+       +----+    +----+----------+------------+----------+------------+    +----+
 | id |<----| product_id |    | id |       | id |<---| id | order_id | product_id | quantity | unit_price |--->| id |
 +----+     | tag_id     |--->+----+       +----+    +----+----------+------------+----------+------------+    +----+
            +------------+
            (only 2 FKs, no entity)                  (a real entity: OrderItem)
```
```java
// pure link
@ManyToMany
@JoinTable(name = "product_tags",
        joinColumns = @JoinColumn(name = "product_id"),
        inverseJoinColumns = @JoinColumn(name = "tag_id"))
private Set<Tag> tags = new HashSet<>();
```
For `@ManyToMany` I use a **`Set`**, because with a `List` Hibernate deletes **all** link rows and re-inserts them whenever one link is removed (JPA 10).

**Follow-ups:**

### Q: Which side should be the owning side, and why?
- The side whose table has the **foreign key column**.
  - In one-to-many that's always the many side (`@ManyToOne`), because each child row stores its parent's id.

- JPA requires this for a bidirectional one-to-many: the `@OneToMany` side **must** be the inverse side with `mappedBy`.

---

### Q: What happens if you only add the child to the parent's collection?
- The foreign key is written from the **owning side**, which is still `null`.
  - With a `NOT NULL` column the insert fails, and without one the child is saved with **no parent**.

- That's exactly the mistake helper methods prevent: `order.addItem(item)` always sets `item.order` too.

---

### Q: When would you avoid a bidirectional @OneToMany?
- When the collection can be **large or unbounded**, like customer → all orders ever.
  - Loading `customer.getOrders()` would pull thousands of rows, so I keep only `Order.customer` and use a **paged repository query** (`findByCustomerId(id, pageable)`) instead.

---

### Q: Why do many teams avoid @ManyToMany?
- Because links usually **gain data later** (added date, quantity, role), and a hidden join table can't hold it, so the mapping has to be rewritten anyway.

- A join entity is also easier to **query, paginate and audit**, and avoids the delete-and-reinsert behavior of `@ManyToMany` with a `List`.

## JPA 9 — Cascade types vs orphanRemoval

**Answer:**
- **Cascade** means "when I do an operation on the parent, do the same on its children".
  - For example, `CascadeType.PERSIST` saves the order's items when I save the order, and `CascadeType.REMOVE` deletes them when I delete the order.

- **`orphanRemoval = true`** deletes a child when it's **removed from the parent's collection**, even though the parent itself still exists.
  - A child without its parent is an "orphan", and Hibernate deletes it.

- So **cascade REMOVE** fires only when the **parent is deleted**, while **orphanRemoval** also fires when a child is **unlinked**.
  - I use both together for children that **belong to exactly one parent** (order → order items), and never on relationships to shared entities like `@ManyToOne` to product.

**Key points:**
- **Cascade types**:
  - `PERSIST` (save new), `MERGE` (merge detached), `REMOVE` (delete), `REFRESH` (reload from the database), `DETACH`, and **`ALL`** for all of them.
  - They're set on the relationship from parent to children.
```java
@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
private List<OrderItem> items = new ArrayList<>();
```

- **What each setting does**:
```text
 Action on the order              cascade = ALL only          cascade = ALL + orphanRemoval
 -------------------------------  --------------------------  -----------------------------
 save(new order with items)       items INSERTed              items INSERTed
 delete(order)                    items DELETEd first         items DELETEd first
 order.removeItem(item)           item NOT deleted: only      item DELETEd
                                  order_id set to NULL
                                  (fails if NOT NULL)
```

- **Cascade only goes from parent to child**:
  - It belongs on `@OneToMany`/`@OneToOne` towards children the parent **owns**.
  - Putting `CascadeType.REMOVE` on a `@ManyToOne` is a classic bug, because deleting one order item would try to **delete the product** that other orders still use.
```java
// WRONG: deleting an order item would delete the product
@ManyToOne(cascade = CascadeType.REMOVE)
private Product product;
```

- **orphanRemoval works through the collection**:
  - `order.removeItem(item)` takes the item out of the list, and at flush Hibernate runs `DELETE FROM order_items WHERE id = ?`.
  - I never call `orderItemRepository.delete(...)`, and I don't even need a repository for items.

- **Cascades only run through the EntityManager**:
  - `delete(order)` loads the items and deletes them one by one first.
  - A **JPQL bulk delete** (`DELETE FROM Order o WHERE ...`) or `deleteAllInBatch()` goes straight to SQL and **skips cascades and orphanRemoval**, so it fails on the foreign key or leaves child rows behind.

- **For large child collections**, cascade REMOVE is slow because it loads every child first.
  - The database can do it instead with **`ON DELETE CASCADE`** on the foreign key, which Hibernate can declare with `@OnDelete(action = OnDeleteAction.CASCADE)`.
```sql
order_id BIGINT NOT NULL REFERENCES orders (id) ON DELETE CASCADE
```

**Follow-ups:**

### Q: Why shouldn't you cascade on a @ManyToOne or @ManyToMany?
- Because the target is **shared**: many order items point to the same product, and many products share the same tag.
  - Cascading REMOVE would delete the shared entity, or fail on the foreign keys of everything else that still uses it.

---

### Q: What causes "A collection with cascade=all-delete-orphan was no longer referenced"?
- Replacing the collection object, for example `order.setItems(new ArrayList<>())`.
  - Hibernate tracks the **original collection instance** to find orphans, so with orphanRemoval I must **change the existing list** (`items.clear()`, `add`, `remove`) instead of assigning a new one.

---

### Q: Does a JPQL DELETE cascade to children?
- No.
  - Bulk JPQL and native deletes **bypass the persistence context**, so no cascades, no orphanRemoval and no lifecycle callbacks run.
  - I either delete the children first in another query, or rely on `ON DELETE CASCADE` in the database.

---

### Q: JPA cascade REMOVE or database ON DELETE CASCADE?
- **JPA cascade** runs entity callbacks and keeps the persistence context consistent, but it loads and deletes children **one by one**.
  - **`ON DELETE CASCADE`** is a single fast database operation that also protects against deletes from other tools, but Hibernate doesn't know about it, so already loaded children can become stale in memory.

- For small owned collections like order items, JPA cascade is fine.
  - For huge ones, or bulk deletes, the database rule wins.

## JPA 10 — List vs Set for to-many; MultipleBagFetchException

**Answer:**
- In Hibernate, a `List` mapped without `@OrderColumn` is a **bag**: an unordered collection that allows duplicates.
  - A `Set` allows no duplicates.
  - For a normal `@OneToMany(mappedBy = ...)` both work fine, and the difference only shows up in a few specific situations.

- The best known one is **`MultipleBagFetchException`**.
  - If I `join fetch` **two bags in one query**, for example an order's items and its notes, Hibernate refuses.
  - Joining both lists returns **every item paired with every note** (a **Cartesian product**), so rows repeat.
  - A bag allows duplicates, so Hibernate can't tell real duplicates from ones the join created.

- My default is to keep `List` and **fetch one collection per query**, running two queries in the same transaction.
  - Switching to `Set` makes the exception go away, but it only hides the Cartesian product, which still grows as rows × rows.

**Key points:**
- **Bag vs list vs set**:
  - A plain `List` is a **bag**.
  - A `List` with **`@OrderColumn`** is a real indexed list, with a position column in the table.
  - A `Set` is a set.
  - Most entity collections are bags, and that's fine.
```java
@OneToMany(mappedBy = "order")
private List<OrderItem> items = new ArrayList<>();   // bag

@OneToMany(mappedBy = "order")
private Set<OrderNote> notes = new LinkedHashSet<>(); // set
```

- **Why two bags can't be fetched together**:
  - Joining an order to 3 items and 2 notes returns **3 × 2 = 6 rows**.
  - Each item appears twice and each note three times.
  - A bag allows duplicates, so Hibernate can't know whether "item 1, item 1" is real data or a join artifact.
  - It throws instead of returning wrong data.
```
order 1 ─┬─ item A ─┬─ note X      6 rows for 1 order:
         │          └─ note Y      A-X, A-Y, B-X, B-Y, C-X, C-Y
         ├─ item B ─┬─ note X
         │          └─ note Y
         └─ item C ─┬─ note X
                    └─ note Y
```

- **The right fix is one collection per query.**
  - Inside one transaction, the second query returns the **same Order instance** from the persistence context and fills in the other collection.
  - That's 2 small queries instead of one huge joined result.
```java
@Query("select o from Order o left join fetch o.items where o.id = :id")
Optional<Order> findWithItems(Long id);

@Query("select o from Order o left join fetch o.notes where o.id = :id")
Optional<Order> findWithNotes(Long id);
```

- **Changing to `Set` is the tempting fix, but often wrong.**
  - The query runs, but it still returns the full Cartesian product (rows grow as items × notes), which gets slow with real data.
  - A `Set` also depends on **`equals()`/`hashCode()`** (JPA 11).

- **For `@ManyToMany` and `@ElementCollection`, prefer `Set`.**
  - Removing one element from a **bag** there makes Hibernate **delete every row** in the join table for that owner and reinsert the rest, because a bag has no identity per row.
  - A `Set` deletes just the one row.

- **What changed in Hibernate 6+**:
  - Results from a `join fetch` are **deduplicated automatically**, so the old `select distinct o ...` trick is no longer needed to avoid duplicate parents.
  - The bag rule itself is unchanged.

**Follow-ups:**

### Q: Why does switching to Set make the exception go away, and why is it still a problem?
- A `Set` can't hold duplicates, so Hibernate can safely **collapse the repeated rows** and the exception disappears.
  - The database still sends back items × notes rows, though, so with 50 items and 20 notes one order becomes **1,000 rows**.

- Splitting into separate queries, or batch fetching, avoids the multiplication completely.

---

### Q: How do I keep a to-many collection ordered?
- **`@OrderBy("createdAt DESC")`** adds an `ORDER BY` when the collection is loaded, which works with bags and with a `LinkedHashSet`.
  - **`@OrderColumn`** stores the position in an extra column, which is only worth it when users can **reorder** items by hand.
```java
@OneToMany(mappedBy = "order")
@OrderBy("createdAt DESC")
private List<OrderNote> notes = new ArrayList<>();
```

---

### Q: What are the other ways to load several collections without MultipleBagFetchException?
- **Batch fetching** with `hibernate.default_batch_fetch_size` (or `@BatchSize`) loads each lazy collection for many parents in one `IN (...)` query.
  - This scales well for lists of orders.

- An **`@EntityGraph`** with two bag attributes hits the same exception, because it generates the same joins.
  - Covered in the N+1 question (JPA 15).

## JPA 11 — equals()/hashCode() for entities

**Answer:**
- Inside **one persistence context**, the default `Object` equality already works.
  - Hibernate guarantees **one Java instance per database row**, so `==` is enough.
  - Problems start when I compare entities from **different persistence contexts** (detached ones), or put **new entities into a `HashSet`** before they're saved.

- A good entity `equals()`/`hashCode()` must stay **consistent through every entity state**.
  - The same object must be equal to itself, with the same hash, before persist, after persist, and after it's loaded again in another transaction.

- My default choices:
  - An **immutable business key** if one exists, such as a SKU.
  - An **assigned UUID** set in the constructor.
  - For generated ids, `equals()` on the id with a **constant `hashCode()`**.
- I never use all fields or Lombok `@Data`.

**Key points:**
- **When the default is fine**:
  - If I only compare entities inside one transaction and use `List` collections, `Object.equals()` (identity) works.
  - Overriding matters for **`Set` collections**, comparing **detached** entities, and entities that come from **different transactions**.

- **The classic bug: a hash based on a generated id.**
  - The id is `null` before persist and becomes `51` at flush, so the **hashCode changes** while the object sits inside a `HashSet`.
  - After that, `contains()` and `remove()` can't find it, because they look in the wrong bucket.
```java
Set<OrderItem> set = new HashSet<>();
set.add(item);            // hashCode computed with id = null
entityManager.persist(item); entityManager.flush();  // id becomes 51
set.contains(item);       // false, if hashCode() uses id
```

- **Recipe for generated ids**:
  - `equals()` compares the id **only when it's not null**, so two new entities are never equal.
  - `hashCode()` returns a **constant per class**, so it never changes.
  - Use **`instanceof`** and **`getId()`**, not `getClass()` or the field directly, because Hibernate **proxies** are subclasses whose fields stay empty.
```java
@Override
public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof OrderItem other)) return false;
    return id != null && id.equals(other.getId());
}

@Override
public int hashCode() {
    return OrderItem.class.hashCode();
}
```

- **Assigned UUID makes it easy**:
  - If the id is created in the constructor (`this.id = UUID.randomUUID()`), it **never changes**.
  - Both `equals()` and `hashCode()` can simply use it, like `ProductReview` does.
```java
@Override
public boolean equals(Object o) {
    return this == o || (o instanceof ProductReview other && id.equals(other.getId()));
}

@Override
public int hashCode() {
    return id.hashCode();
}
```

- **Business key**:
  - An **immutable, unique** natural value such as a product SKU, an ISBN or a username is the most meaningful key.
  - It must really never change, and it should have a **unique constraint** in the database.

- **Never use all fields or Lombok `@Data`/`@EqualsAndHashCode` on entities.**
  - Mutable fields change the hash, lazy associations trigger **extra queries** or a `LazyInitializationException`, and bidirectional links cause a **`StackOverflowError`** (order → items → order).
  - The same applies to Lombok's `@ToString`.

**Follow-ups:**

### Q: Doesn't a constant hashCode() make HashSet slow?
- Yes, in theory: every entity of that class lands in the **same bucket**, so lookups become a linear scan.
  - In practice, entity collections belong to one parent and are small, like an order's items, so it doesn't matter.

- I wouldn't put thousands of entities into one `HashSet`.
  - For large data, I work with ids or query the database instead.

---

### Q: Why use instanceof and getId() instead of getClass() and the id field?
- A lazy reference like `getReferenceById()` returns a **Hibernate proxy**, a generated **subclass** of the entity.
  - `getClass()` would return the proxy class, so a real entity and its proxy would never be equal.

- The proxy's own fields are empty, and only **method calls** go to the real data.
  - So I compare with `other.getId()`, not `other.id`.

---

### Q: Why not use the generated id in hashCode() if I handle null?
- Because the hash still **changes** once the id is assigned (null → 51), which breaks any hash-based collection that already holds the object.
  - The id is fine for `equals()`, but `hashCode()` must stay the same through the entity's whole life.

---

### Q: Can I use Java records as entities?
- No.
  - JPA entities need a **no-arg constructor**, **mutable state** for dirty checking, and a **non-final class** for proxies.
  - Records are final and immutable.

- Records are perfect for **DTOs** and **projections**, like `OrderResponse`, and for `@Embeddable` values in newer Hibernate versions.

## JPA 12 — @Embeddable, inheritance strategies, enum mapping (STRING vs ORDINAL), AttributeConverter, composite keys (@EmbeddedId)

**Answer:**
- These are the tools for mapping richer Java types onto plain table columns:
  - An **`@Embeddable`** is a value object (like an address) whose fields are stored as **columns of the owning table**, with no table or id of its own.
  - An **`AttributeConverter`** turns any Java type into one column value and back.
  - **Enums** should be stored with **`EnumType.STRING`**, never the default **ORDINAL**.

- **Inheritance** maps a class hierarchy to tables in one of three ways:
  - **SINGLE_TABLE**: one table with a discriminator column. It's the fastest and the default.
  - **JOINED**: one table per class, joined by the primary key.
  - **TABLE_PER_CLASS**: a full table per concrete class.
- When I only want to share fields like `createdAt`, I use **`@MappedSuperclass`**, which isn't an entity hierarchy at all.

- A **composite key** is a primary key made of several columns.
  - I model it as an `@Embeddable` id class used with **`@EmbeddedId`**, and it needs proper `equals()`/`hashCode()`.

**Key points:**
- **`@Embeddable` value objects** group related columns into one meaningful type, like `Address` or `Money`.
  - Since Hibernate 6.2 an embeddable can be a **Java record**.
  - **`@AttributeOverride`** renames the columns, so the same type can be reused as a shipping address and a billing address.
```java
@Embeddable
public record Address(String street, String city, String postalCode, String country) {}

@Embedded
@AttributeOverride(name = "city", column = @Column(name = "shipping_city"))
private Address shippingAddress;
```

- **Enums: STRING, not ORDINAL.**
  - ORDINAL stores the **position** (0, 1, 2), so adding or reordering a constant silently turns existing `PAID` rows into `SHIPPED`.
  - STRING stores the **name**, which is readable in SQL and safe to reorder.
  - Renaming a constant then needs a migration.
```java
@Enumerated(EnumType.STRING)
@Column(nullable = false, length = 20)
private OrderStatus status;
```

- **`AttributeConverter`** handles anything with a custom column representation:
  - enums stored as **stable short codes** (`"PP"` for `PAYPAL`), so Java names can change freely,
  - value types like `Sku` or `EmailAddress`,
  - JSON or encrypted columns.
- With **`autoApply = true`** it's used for every attribute of that type automatically.
```java
@Converter(autoApply = true)
public class PaymentMethodConverter implements AttributeConverter<PaymentMethod, String> {
    public String convertToDatabaseColumn(PaymentMethod m) { return m == null ? null : m.getCode(); }
    public PaymentMethod convertToEntityAttribute(String code) { return code == null ? null : PaymentMethod.fromCode(code); }
}
```

- **Inheritance strategies**:
  - **SINGLE_TABLE**: all subclasses in one table plus a `DTYPE` discriminator. No joins and fast polymorphic queries, but subclass columns must be **nullable**.
  - **JOINED**: a normalized table per subclass with NOT NULL columns allowed, but every load **joins** the tables.
  - **TABLE_PER_CLASS**: polymorphic queries need a slow **UNION**, so it's rarely used.
```java
@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "payment_type")
public abstract class Payment { @Id @GeneratedValue private Long id; private BigDecimal amount; }

@Entity @DiscriminatorValue("CARD")
public class CardPayment extends Payment { private String last4Digits; }
```

- **`@MappedSuperclass`** only **shares mapped fields** (id, audit timestamps, `@Version`) with entities.
  - It has no table and you can't query it, so it's the right tool when there's no real "is-a" relationship.
```java
@MappedSuperclass
public abstract class AuditableEntity {
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
```

- **Composite keys with `@EmbeddedId`**:
  - The id class is an `@Embeddable` that implements **`Serializable`**, with **value-based `equals()`/`hashCode()`**, so a record is ideal.
  - **`@MapsId`** links a key part to a relationship.
  - **`@IdClass`** is the older alternative, which repeats the id fields in the entity.
  - Many teams prefer a **surrogate id** plus a **unique constraint** on the columns instead.
```java
@Embeddable
public record WishlistItemId(Long customerId, Long productId) implements Serializable {}

@Entity
public class WishlistItem {
    @EmbeddedId private WishlistItemId id;
    @MapsId("productId") @ManyToOne(fetch = FetchType.LAZY) private Product product;
}
```

**Follow-ups:**

### Q: Embeddable vs a separate entity — how do I choose?
- An **embeddable** has **no identity or lifecycle of its own**: it's saved, loaded and deleted together with its owner, and two addresses with the same values are interchangeable.
  - A separate **entity** has its own id and can be **shared or referenced** from several places, like a customer's saved address book.

- If nothing ever needs to point at it directly, an embeddable is simpler and needs no join.

---

### Q: What happens when all columns of an embedded object are NULL?
- Hibernate loads the embedded field as **`null`**, not as an object with null fields.
  - Code that reads `order.getShippingAddress().city()` must handle that, for example old rows from before the column existed.

---

### Q: Which inheritance strategy would you pick?
- **SINGLE_TABLE** by default, because it's the fastest, and polymorphic queries like "all payments" need no joins.
  - I switch to **JOINED** when subclasses have many columns that must be **NOT NULL**, or when the data should be normalized.

- I avoid TABLE_PER_CLASS, and I often prefer **composition** or `@MappedSuperclass` over entity inheritance altogether.

---

### Q: @Enumerated(STRING) or an AttributeConverter for enums?
- **STRING** is enough when the constant names are stable and readable.
  - A **converter** is better when the database must store **fixed codes** shared with other systems, or when I want to rename Java constants without a data migration.

- Note that `@Enumerated` and a converter can't both apply to the same attribute.

## JPA 13 — LAZY vs EAGER; why ManyToOne should be lazy

**Answer:**
- The **fetch type** decides **when** an association is loaded:
  - **EAGER** loads it right away together with the owning entity.
  - **LAZY** gives back a **proxy** or an uninitialized collection, and loads the data only on first access, which needs an **open persistence context**.

- The JPA defaults are inconsistent.
  - **`@ManyToOne` and `@OneToOne` are EAGER** by default, while `@OneToMany` and `@ManyToMany` are LAZY.
  - The common advice is to make **every association LAZY** and fetch what each use case needs explicitly with `join fetch` or an entity graph.

- EAGER is dangerous because it's **global and can't be turned off per query**.
  - Every query for an entity also loads its EAGER associations, even when nobody uses them.
  - With JPQL queries it even causes **N+1 selects**: one extra select per distinct parent.

**Key points:**
- **How LAZY works**:
  - For a `@ManyToOne(fetch = LAZY)`, Hibernate puts a **proxy** (a generated subclass that holds only the id) in the field.
  - The first call to a real getter, like `getCustomerEmail()`, runs the select.
  - Calling **`getId()` on the proxy is free**, because the id is already known from the foreign key column.
```java
@ManyToOne(fetch = FetchType.LAZY, optional = false)
@JoinColumn(name = "order_id", nullable = false)
private Order order;

item.getOrder().getId();            // no SQL, the FK value is enough
item.getOrder().getCustomerEmail(); // SELECT ... FROM orders WHERE id = ?
```

- **EAGER behaves differently depending on how you load**:
  - With `findById()`/`em.find()`, Hibernate adds a **join** to the same query.
  - With **JPQL or derived queries**, Hibernate first runs your query, then a **separate select for each distinct parent** to satisfy EAGER. That's the **N+1 problem**, created by the mapping itself.
```
findTop20ByProductIdOrderByIdDesc(1)  with  order = EAGER

select ... from order_items where product_id = ?   -- 1 query, 20 items
select ... from orders where id = ?                -- +1 per distinct order
select ... from orders where id = ?
...
```

- **Why `@ManyToOne` should be LAZY**:
  - It's EAGER by default, and every item → order → customer → ... chain of to-one links gets loaded on every query.
  - A list screen that only needs item quantities ends up pulling half the database.
  - **LAZY plus explicit fetching** means each use case loads exactly what it needs.

- **Fetch per use case, not per mapping**:
  - Keep the mapping LAZY, and when a screen needs the association, use **`join fetch`** or **`@EntityGraph`** in that one repository method.
  - This is covered in detail under N+1 (JPA 15).
```java
@Query("select i from OrderItem i join fetch i.order where i.product.id = :productId")
List<OrderItem> findWithOrderByProductId(Long productId);
```

- **The cost of LAZY**:
  - Touching an uninitialized proxy after the transaction is closed throws **`LazyInitializationException`**.
  - The fix is to fetch what you need **inside the service transaction** and map to DTOs there, **not** to switch to EAGER or enable open-in-view (JPA 14).

- **The `@OneToOne` caveat**:
  - On the **inverse side** (`mappedBy`), LAZY often doesn't work.
  - Hibernate must query to find out whether the related row exists, so it can decide between null and a proxy.
  - The usual fix is to map only the owning side, or to share the primary key with **`@MapsId`**.

**Follow-ups:**

### Q: If EAGER is bad, why is it the default for @ManyToOne?
- It's a **historical JPA 1.0 decision**, kept for backward compatibility.
  - Hibernate's own documentation recommends overriding it and making every to-one association **LAZY**.

---

### Q: Does EAGER solve the N+1 problem?
- No, it often **causes** it.
  - With JPQL, EAGER associations are loaded by **extra selects after the query**, one per distinct parent.
  - The real fixes are **`join fetch`**, **entity graphs**, or **batch fetching**, applied in the queries that need the data.

---

### Q: What is a Hibernate proxy, and when is it initialized?
- A proxy is a runtime **subclass** of the entity that holds only the **id**, and it loads the real row on the first call to any non-id method.
  - That's why entity classes and their methods must not be **final**.

- `Hibernate.isInitialized(entity)` tells you whether it's loaded yet, and `Hibernate.initialize(entity)` forces the load inside a transaction.

---

### Q: Can I make a single query load a LAZY association eagerly?
- Yes.
  - That's exactly what **`join fetch`**, **`@EntityGraph(attributePaths = "order")`** and **fetch profiles** are for.
  - The opposite is impossible: you **can't make an EAGER mapping lazy** in one query, which is why LAZY is the safe default.

## JPA 14 — LazyInitializationException and open-in-view (OSIV) — right fixes vs anti-patterns

**Answer:**
- A **`LazyInitializationException`** happens when code touches a **LAZY association that was never loaded** after its **persistence context has closed**.
  - The entity is detached, so Hibernate has no session left to run the select.
  - A typical example is a controller or Jackson calling `order.getItems()` after the service transaction has finished.

- **Open Session in View (OSIV)** keeps the persistence context open for the **whole HTTP request**, including view rendering and JSON serialization, so lazy loading "just works" in the controller.
  - Spring Boot enables it **by default** (`spring.jpa.open-in-view=true`) and logs a warning about it at startup.

- The right fix is to **load exactly what the use case needs inside the service transaction**, using `join fetch`, an entity graph or a DTO projection, and to **map to DTOs there**.
  - I set `open-in-view: false` and treat the exception as a signal that a query is missing a fetch.

**Key points:**
- **Why the exception happens**:
  - The transaction and the persistence context end when the `@Transactional` service method returns.
  - Any LAZY proxy or collection that wasn't touched by then stays **uninitialized forever** for that entity instance.
```
failed to lazily initialize a collection of role:
com.shoplite.order.Order.items: could not initialize proxy - no Session
```

- **Right fix 1: fetch in the query.**
  - Use `join fetch` or `@EntityGraph` in the repository method for that use case, so one query loads the order, its items and their products together.
```java
@Query("select o from Order o left join fetch o.items i left join fetch i.product " +
       "where o.customerEmail = :email order by o.placedAt desc")
List<Order> findWithItemsByCustomerEmail(String email);
```

- **Right fix 2: map to DTOs inside the transaction.**
  - The service returns `OrderResponse` records, never entities, so the controller and Jackson **never see a lazy proxy**.
  - A **DTO projection** query (`select new ...`) is even better for read-only screens, because it skips entities completely (JPA 16).
```java
public List<OrderResponse> findOrderHistory(String email) {   // class is @Transactional(readOnly = true)
    return orderRepository.findWithItemsByCustomerEmail(email).stream()
            .map(OrderResponse::from)
            .toList();
}
```

- **Why OSIV is an anti-pattern**:
  - It holds a **database connection for the entire request**, including slow serialization and remote calls, which can exhaust the HikariCP pool under load.
  - It **hides N+1 queries** by letting lazy loads fire silently from the web layer.
  - Those loads run **outside any transaction**, in auto-commit mode.

- **Other anti-patterns**:
  - **Switching to EAGER** fixes one screen and slows every other query.
  - **`hibernate.enable_lazy_load_no_trans=true`** opens a new connection and session for **every lazy load**.
  - **Calling getters just to initialize** things (`order.getItems().size()`) hides the problem.
  - **Returning entities from controllers** couples the JSON shape to the mapping.

- **OSIV and `@Transactional` are different things**:
  - With OSIV, the **persistence context** stays open after the service returns, but the **transaction** has already committed.
  - Lazy loads in the controller still work, while changes made there are **not flushed**.

**Follow-ups:**

### Q: Why does Spring Boot enable open-in-view by default if it's an anti-pattern?
- For **convenience and backward compatibility**: it makes simple apps and server-rendered views work without thinking about fetching.
  - That's why Boot logs a **WARN** at startup when you haven't set the property yourself, telling you to decide explicitly.

- For REST APIs, I set `spring.jpa.open-in-view: false`.

---

### Q: Is Hibernate.initialize() a valid fix?
- It's acceptable **inside the service transaction** when a use case conditionally needs an association.
  - It's still an **extra select per entity**, though, so for lists it creates N+1.

- A `join fetch` or entity graph that loads everything in one query is usually better.

---

### Q: What happens to the exception if I just add @Transactional to the controller?
- It disappears, because the persistence context now lives as long as the controller method.
  - But it's the same problem as OSIV on a smaller scale: **transaction boundaries leak into the web layer**, connections are held longer, and N+1 queries stay hidden.

- Transactions belong on **services**, and fetching belongs in **queries**.

---

### Q: How do you detect lazy-loading problems early?
- Run with **`open-in-view: false`**, so missing fetches fail fast in tests instead of silently running extra queries.
  - Watch the **SQL log** or **`generate_statistics`** for the number of queries per request, or use tools that assert query counts in tests.

## JPA 15 — N+1 problem — JOIN FETCH, @EntityGraph, batch size

**Answer:**
- The **N+1 problem** means running **1 query** to load N parents, then **N more queries** to load a lazy association for each of them.
  - For example, loading 20 orders and then running one `select ... from order_items` per order as the code touches `order.getItems()`.
  - It's invisible in the code, quick with test data, and slow in production.

- There are three main fixes:
  - **`JOIN FETCH`** in a JPQL query loads the association in the **same SQL query**.
  - **`@EntityGraph`** does the same thing **declaratively** on a repository method.
  - **Batch fetching** (`hibernate.default_batch_fetch_size`) keeps lazy loading but loads the association for many parents at once with **one `IN (...)` query**, which turns N+1 into **1 + 1**.

- My rule:
  - For a **single entity** or a **non-paged list**, use join fetch or an entity graph.
  - For **paged lists of parents with collections**, use batch fetching. Before Hibernate 7, a collection fetch join on a paged query forced **in-memory pagination**.
  - Turn on batch fetching globally as a safety net.

**Key points:**
- **How to spot it**:
  - The SQL log shows the same select repeated with a different id each time (`select ... from order_items where order_id=?` over and over).
  - `generate_statistics` reports a high **query count per request**.
  - EAGER mappings with JPQL cause N+1 too (JPA 13).
```
select ... from orders ... limit 5                       -- 1
select ... from order_items where order_id=?  (x5)      -- N
select ... from products where id=?           (x M)     -- even more
```

- **JOIN FETCH**:
  - One query with joins, and the association arrives already initialized.
  - Fetching a collection **duplicates parent rows** in SQL (one per child), and Hibernate 6+ **deduplicates the entities automatically**.
```java
@Query("select o from Order o left join fetch o.items i left join fetch i.product where o.id = :id")
Optional<Order> findWithItemsById(Long id);
```

- **`@EntityGraph`**:
  - The same join fetch, declared with **attribute paths**, so a derived query or `findById` can be reused without writing JPQL.
  - Nested paths like `items.product` work too.
```java
@EntityGraph(attributePaths = {"items", "items.product"})
Optional<Order> findWithItemsById(Long id);
```

- **Batch fetching**:
  - With `default_batch_fetch_size: 50`, the first time any order's `items` is touched, Hibernate loads items for **up to 50 orders in one query** (`where order_id = any (?)` or `in (...)`).
  - The same happens for products.
  - You can also set it per association with `@BatchSize(size = 50)`.
```yaml
spring:
  jpa:
    properties:
      hibernate:
        default_batch_fetch_size: 50
```

- **Pagination plus a collection fetch (what changed in Hibernate 7)**:
  - When a query join-fetches `o.items`, the SQL result has **one row per item**, not per order.
  - So "first 10 rows" might be just 3 orders.
  - **Hibernate 5/6** therefore loaded **all matching rows** and did the paging **in memory**, with a warning in the log (`HHH90003004 ... applying in memory`). That's the classic interview answer.
  - **Hibernate 7** first picks the page of **orders** in a subquery, then joins their items, so the limit counts orders as you'd expect.
```sql
select o.*, i.*, p.*
from (select ... from orders order by placed_at desc offset ? rows fetch first ? rows only) o
left join order_items i on o.id = i.order_id
left join products p on p.id = i.product_id
```
  - On older versions, the fixes are to page the parents and let **batch fetching** load the children, or to page the **ids** first and then join fetch by `id in (:ids)`.
  - Batch fetching is still a good default, because it keeps the page query small and also works for nested collections.

- **Other options**:
  - **DTO projections**, covered in JPA 16, select exactly the needed columns in one query.
  - **`@Fetch(FetchMode.SUBSELECT)`** loads all children with a subquery that repeats the original query.
  - **To-one fetch joins** are always safe with pagination, because they don't multiply rows.

**Follow-ups:**

### Q: JOIN FETCH vs @EntityGraph — which one?
- They produce the **same SQL join**.
  - `@EntityGraph` is handy on **derived queries** and `findById`, and it keeps the query text clean.
  - `JOIN FETCH` is better when the query already has custom JPQL with conditions or aliases.

- With entity graphs, a **fetch graph** treats everything not listed as lazy, while a **load graph** keeps the mapping defaults for unlisted attributes.
  - Spring Data uses a fetch graph by default.

---

### Q: Why can't I just JOIN FETCH everything?
- Fetching **two bags** at once throws `MultipleBagFetchException`, and fetching two collections as Sets creates a **Cartesian product** of rows (JPA 10).
  - Before Hibernate 7, collection fetches also **broke pagination** (in-memory paging).

- Join fetch is great for one or two associations of a single parent.
  - For wide object graphs, use batch fetching, separate queries or projections.

---

### Q: What is a good value for default_batch_fetch_size?
- A value between **10 and 100** is common, and I usually use 50 to match the page sizes.
  - Hibernate sends the ids as one array or IN list, so a larger value means fewer round trips with bigger parameter lists.

- Because it's global, it quietly removes most N+1 cases even in code nobody optimized.

---

### Q: How do you prevent N+1 from coming back?
- Keep **`open-in-view: false`** and every association **LAZY**, and use fetch strategies per use case.
  - Then add tests that **assert the query count** for important endpoints, using Hibernate `Statistics` or a datasource proxy library, so a regression fails the build.

## JPA 16 — Projections — interface, DTO, record

**Answer:**
- A **projection** means reading only the columns a use case needs, rather than loading full managed entities.
  - The result is **read-only data**, so there is no dirty checking, no persistence context overhead and no lazy-loading surprises.

- Spring Data supports **interface projections**, where you declare getters and Spring returns a proxy, and **class-based DTO projections**, where results go into a class or **record** through its constructor.
  - In custom JPQL, a DTO is built with a **constructor expression**, `select new com.x.Dto(...)`.

- I use entities when I'm going to **change** data, and projections for **read-heavy** endpoints such as lists, search, reports and aggregates.
  - Today a **record** is the usual DTO, because it is immutable, short and maps cleanly to JSON.

**Key points:**
- **Closed interface projection**:
  - Every getter matches an entity property, so Spring Data **selects only those columns**.
  - It works with derived queries and with `@Query`.
```java
public interface ProductLookup {
    Long getId();
    String getName();
    BigDecimal getPrice();
}
List<ProductLookup> findTop10ByNameContainingIgnoreCaseOrderByName(String name);
// select p.id, p.name, p.price from products p where upper(p.name) like upper(?) ...
```

- **Open interface projection**:
  - A getter uses `@Value("#{target.name + ' ' + target.price}")` with SpEL.
  - Spring can't know which columns the expression needs, so it **loads the whole entity** and loses the performance benefit.

- **Record / DTO via a constructor expression**:
  - This is the cleanest way to return **aggregates** or data from several tables.
  - The class name must be **fully qualified**, and the argument types must match a constructor exactly.
```java
public record OrderSummary(Long id, Instant placedAt, OrderStatus status,
                           Long itemCount, BigDecimal total) {}

@Query("""
    select new com.shoplite.order.OrderSummary(
        o.id, o.placedAt, o.status, count(i), coalesce(sum(i.unitPrice * i.quantity), 0))
    from Order o left join o.items i
    where o.customerEmail = :email
    group by o.id, o.placedAt, o.status
    order by o.placedAt desc""")
List<OrderSummary> findSummariesByCustomerEmail(String email);
```

- **Derived queries can return records too**:
  - Spring Data matches the **constructor parameter names** to entity properties, for example `List<ProductPrice> findByPriceLessThan(BigDecimal max)` with `record ProductPrice(String name, BigDecimal price)`.
  - Recent Spring Data versions also turn a JPQL query that selects plain properties into a constructor expression when the method returns a DTO.

- **Dynamic projections**: one repository method can return different shapes, chosen by the caller with a `Class<T>` parameter.
```java
<T> List<T> findByCustomerEmail(String email, Class<T> type);
repo.findByCustomerEmail(email, OrderSummaryView.class);
```

- **Nested projections**:
  - A getter can return another projection, such as `ProductView getProduct()` for a to-one association.
  - Nesting **collections** in an interface projection usually loads entities again and can cause N+1, so for lists of children I use separate queries.

**Follow-ups:**

### Q: Interface projection or record DTO — which do you prefer?
- **Interface projections** need no constructor and work directly on derived queries, which is quick for simple read models.
  - They are **proxies**, though, so they are harder to construct in tests and their equality and serialization rely on Spring's proxy behaviour.

- **Records** are plain objects, easy to test and reuse in the API layer, and the natural choice for **aggregates** or joins.
  - In practice I use records for most read models and interface projections for quick lookups.

---

### Q: Are projected objects managed by the persistence context?
- No.
  - Only **entities** are managed.
  - A projection is a **snapshot of values**, so changing it updates nothing, and there is no first-level cache entry or dirty check for it.

- That's exactly why projections are cheaper for large read queries: Hibernate skips building and tracking entity snapshots.

---

### Q: Why not just map entities to DTOs in the service?
- Mapping entities works and is fine for detail views, but it still **loads every column** and may trigger **lazy loads** for associations.
  - For list and report endpoints, a projection reads less data and runs one predictable query.

- Projections also avoid `LazyInitializationException` entirely, because there are no proxies to initialize later.

---

### Q: Can projections be used with pagination and native queries?
- Yes.
  - A projection method can take a `Pageable` and return `Page<ProductLookup>`, and Spring Data runs a separate **count query**.
  - For aggregate queries with `group by`, I usually give an explicit `countQuery`.

- With **native queries**, interface projections work by **matching column aliases** to getter names, such as `select p.name as name`.
  - That makes them a handy way to read native results without `Object[]`.

## JPA 17 — Efficient batch inserts/updates

**Answer:**
- **JDBC batching** sends many statements of the **same SQL** to the database in one round trip instead of one by one.
  - Hibernate does it only when **`hibernate.jdbc.batch_size`** is set, because batching is **off by default**.

- Batching has two requirements:
  - Ids must come from a **SEQUENCE**, because with **IDENTITY** each insert has to run immediately to get its id.
  - **`order_inserts` / `order_updates`** should be on, so Hibernate puts statements for the same table next to each other and the batches stay full.
- On PostgreSQL, the driver setting **`reWriteBatchedInserts=true`** goes one step further and turns a batch into one multi-row `INSERT`.

- For mass changes, I don't load entities at all.
  - A **bulk JPQL `update`/`delete`** with `@Modifying` runs **one statement** for thousands of rows, but it bypasses the persistence context, so I clear it afterwards.
  - For very large imports, I persist in **chunks** with `flush()` and `clear()` so memory stays flat.

**Key points:**
- **Configuration**:
  - The batch size usually matches the sequence `allocationSize`, typically 30–100.
  - `order_updates` groups updates by entity type the same way `order_inserts` groups inserts.
```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/shoplite?reWriteBatchedInserts=true
  jpa:
    properties:
      hibernate:
        jdbc:
          batch_size: 50
        order_inserts: true
        order_updates: true
```

- **IDENTITY silently disables insert batching**:
  - Hibernate must run the insert immediately to learn the id the database generated.
  - With **SEQUENCE + `allocationSize = 50`**, Hibernate reserves 50 ids with one `nextval` call and can delay and batch the inserts.

- **Batched updates through dirty checking**:
  - Load all rows in **one query** with `findAllById`, change them, and Hibernate flushes the updates as one batch.
  - Loading them one by one with `findById` in a loop adds a SELECT per row.
```java
Map<Long, Product> byId = productRepository.findAllById(ids).stream()
        .collect(Collectors.toMap(Product::getId, Function.identity()));
changes.forEach(c -> byId.get(c.productId()).changePrice(c.price()));
// flush: update products set price=? where id=?  x N, sent as 1 JDBC batch
```

- **`@DynamicUpdate` turns off update batching**:
  - It writes an UPDATE with only the changed columns, built fresh for each row.
  - Hibernate 6 and 7 **never batch** those statements, so 30 changed products mean 30 separate round trips.
  - Without it, every row uses the **same all-columns UPDATE**, and identical statements batch well.
  - So I leave `@DynamicUpdate` off on entities that get updated in bulk.
```
@DynamicUpdate:  update products set price=? where id=?            x30 -> 30 statements, 0 batches
default:         update products set cost_price=?,name=?,price=?,stock_quantity=? where id=?
                                                                   x30 -> 1 JDBC batch
```

- **Bulk JPQL update**:
  - One SQL statement, no entities loaded, no dirty checking.
  - It **skips** entity listeners, `@Version` increments and the second-level cache, and leaves loaded entities **stale**, which is what `clearAutomatically` fixes.
```java
@Modifying(flushAutomatically = true, clearAutomatically = true)
@Query("update Product p set p.price = round(p.price * :factor, 2) " +
       "where lower(p.name) like lower(concat('%', :name, '%'))")
int adjustPrices(String name, BigDecimal factor);
```

- **Chunked imports**:
  - Every persisted entity stays in the persistence context until the transaction ends, so 100,000 rows means 100,000 managed objects plus snapshots.
  - Flushing and clearing every `batch_size` rows keeps memory constant.
  - For pure bulk loads with no entity logic, `JdbcClient` or PostgreSQL **`COPY`** is even faster.
```java
for (int i = 0; i < rows.size(); i++) {
    entityManager.persist(toProduct(rows.get(i)));
    if ((i + 1) % 50 == 0) { entityManager.flush(); entityManager.clear(); }
}
```

**Follow-ups:**

### Q: How do you verify that batching actually happens?
- The `org.hibernate.SQL` log prints **every statement separately** even when they are batched, so it can't prove batching.
  - Instead, set the **`org.hibernate.session.metrics`** logger to DEBUG and read the **Session Metrics** block that Hibernate prints at the end of each session, for example `executing 3 JDBC batches`.
  - For tests, `hibernate.generate_statistics` exposes the same counts through the `Statistics` API.

- To see the database side, turn on PostgreSQL statement logging.
  - With `reWriteBatchedInserts`, each batch shows up as **one multi-row** `insert ... values (...),(...),...`.

---

### Q: Does saveAll() batch by itself?
- No.
  - `saveAll` just **calls `save` in a loop**.
  - The batching comes entirely from the Hibernate configuration at flush time, so `saveAll` without `batch_size` still sends one statement per row.

- A common trap is entities with **assigned ids**, such as UUIDs set in the constructor.
  - `save()` sees a non-null id, assumes the entity exists and calls **`merge`**, which runs a **SELECT per row** first.
  - The fix is to implement **`Persistable.isNew()`** or add a `@Version` field so Spring Data can tell new entities apart.

---

### Q: When do you use bulk JPQL updates instead of dirty checking?
- I use **dirty checking** when each row needs its own value or business logic, such as different prices per product or domain rules in entity methods.
  - Batching keeps it efficient up to thousands of rows.

- I use a **bulk update** when the same rule applies to many rows, such as "raise prices by 10%" or "cancel stale orders".
  - It runs one statement no matter the row count.
  - The trade-off is that it skips listeners, auditing and optimistic locking.

---

### Q: Why set flushAutomatically and clearAutomatically on @Modifying?
- **`flushAutomatically`** writes pending entity changes **before** the bulk statement runs, so the bulk update doesn't work on outdated rows and then get overwritten.
  - **`clearAutomatically`** empties the persistence context **afterwards**, so later reads load fresh values instead of stale managed entities.

- Without them, the same transaction can return the **old price** from the first-level cache even though the database already has the new one.

## JPA 18 — L1 vs L2 cache, query cache

**Answer:**
- The **first-level (L1) cache** is the **persistence context** itself.
  - It belongs to one `EntityManager`, usually one transaction, and it's always on.
  - Loading the same entity twice in a transaction returns the **same object** with only one SELECT, and the cache disappears when the transaction ends.

- The **second-level (L2) cache** is **shared across all sessions** in the application.
  - It's off by default, and it's enabled per entity with a cache provider such as **Caffeine or Ehcache via JCache**.
  - It stores entity data by id, so a `findById` in a new transaction can skip the database.
  - It suits **read-mostly** data like products or countries.

- The **query cache** stores the **result ids or values of a query** for given parameters.
  - It's only useful together with the L2 cache, for queries that run often on rarely changing tables.
  - Hibernate **invalidates it whenever any of the involved tables change**, so on write-heavy tables it gives little benefit.

**Key points:**
- **L1 in action**:
  - Inside one transaction, `findById(1)` twice runs **one** SELECT and returns the identical instance.
  - It also guarantees **repeatable reads** within the transaction, and it's what dirty checking works on.
  - It's not shared, so a new request starts with an empty L1.

- **Enabling L2**:
  - Add a JCache provider, turn the cache on, and mark the entities.
  - With the default `ENABLE_SELECTIVE` shared-cache mode, only annotated entities are cached.
```yaml
spring.jpa.properties.hibernate:
  cache:
    use_second_level_cache: true
    use_query_cache: true
    region.factory_class: jcache
  javax.cache.provider: com.github.benmanes.caffeine.jcache.spi.CaffeineCachingProvider
```
```java
@Entity
@Cacheable
@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
public class Product { ... }
```

- **Concurrency strategies** (how the cache behaves when data changes):
  - **`READ_ONLY`** is for data that never changes, and updating such an entity throws an error.
  - **`READ_WRITE`** makes sure nobody reads a half-finished change from the cache. It's the usual choice.
  - **`NONSTRICT_READ_WRITE`** is faster but may serve old data for a short moment after a change.
  - **`TRANSACTIONAL`** needs a special cache that takes part in distributed transactions, so it's rare.

- **What L2 stores**:
  - Not the entity objects themselves, but their **field values**.
  - Each transaction gets its **own new object** built from those values, so two transactions never share one instance.
  - **Collections** are cached only if the collection field also has `@Cache` (it's stored as a list of ids), and then the child entities must be cached too.

- **Query cache**:
  - Enable it per query with a hint.
  - On a hit, Hibernate gets the ids or values from the cache, and **entity results are then loaded from L2**.
  - Without L2 on the entity, that means one SELECT per row.
```java
@QueryHints(@QueryHint(name = HibernateHints.HINT_CACHEABLE, value = "true"))
List<ProductLookup> findTop10ByNameContainingIgnoreCaseOrderByName(String name);
```

- **Invalidation**:
  - Hibernate keeps the entity cache correct for writes that **go through Hibernate**, including `save` and dirty checking.
  - A **bulk JPQL update** evicts the whole region of that entity.
  - Changes made **outside the application**, such as another service, a SQL script or a manual `UPDATE`, are invisible, and the cache serves **stale data** until the entry expires.
  - So every region needs a sensible **TTL and size limit**.

**Follow-ups:**

### Q: When should you NOT use the second-level cache?
- Skip it for data that is **written often**, for **large tables** that are rarely read twice, and for data that **other systems update directly** in the database.
  - In those cases you pay for cache maintenance and risk stale reads without getting hits.

- In a **cluster**, a local cache like Caffeine is per node, so one node's update doesn't evict the others.
  - You need a distributed or invalidating cache (Hazelcast, Infinispan, Redis-based) or short TTLs.

- In practice, **most production apps leave the L2 cache off**.
  - They fix queries first, then cache DTOs at the service level with Spring's `@Cacheable` (Redis when there are several instances).
  - L2 is turned on only for small, read-mostly **reference data** owned by the service, such as countries, currencies or categories.

---

### Q: Hibernate L2 cache vs Spring's @Cacheable — what's the difference?
- The **Hibernate L2 cache** is transparent and works at the **entity level**.
  - Every `findById`, lazy load or association fetch benefits, and Hibernate keeps it consistent on writes.

- Spring's **`@Cacheable`** caches the **return value of a method**, such as a DTO or a computed result.
  - It sits at the service level and works with any data source.
  - You control eviction yourself with `@CacheEvict` and `@CachePut`.
  - I use it for expensive computed results or remote calls, and Hibernate L2 for hot read-mostly entities.

---

### Q: Does the L1 cache cause problems?
- In **long transactions or batch jobs**, every loaded entity stays in L1 until the end, which grows memory and slows down dirty checking.
  - The fix is to `flush()` and `clear()` in chunks, or to use projections for read-only data.

- It can also return **stale data within a transaction** after a bulk update or native SQL, because the managed entity isn't refreshed.
  - That's why `@Modifying(clearAutomatically = true)` or `entityManager.refresh()` exists.

---

### Q: Why is the query cache often disabled in practice?
- Any insert, update or delete on a table **invalidates every cached query** that uses it, through the update-timestamps region.
  - On busy tables the hit rate is close to zero, and the cache only adds overhead.

- It pays off only for **frequent, identical queries on rarely changing tables**, such as reference data lookups.
  - Even then, many teams prefer caching the result at the service level with Spring's `@Cacheable`.
