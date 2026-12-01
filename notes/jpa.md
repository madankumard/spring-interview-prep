# Spring Data JPA — Notes

## JPA 1 — JDBC vs JPA vs Hibernate vs Spring Data JPA

**Answer:**
- They are **layers stacked on top of each other**, not competitors. **JDBC** is the lowest layer: the standard Java API for talking to a database, where I write the SQL myself and map every `ResultSet` row to an object by hand.

- **JPA** (Jakarta Persistence) is a **specification**: just interfaces and annotations like `@Entity` and `EntityManager` that describe how objects map to tables. **Hibernate** is the most popular **implementation** of that spec: it generates the SQL and runs it over JDBC.

- **Spring Data JPA** sits on top of JPA. I only declare a **repository interface**, and Spring generates the implementation at runtime, so CRUD, paging and simple queries need no code. Underneath it's still Spring Data → JPA → Hibernate → JDBC → database.

**Key points:**
- **JDBC** gives **full control** over the SQL but has the most boilerplate: connections, statements, row mapping and checked `SQLException`s. Spring's **`JdbcClient`** (Spring 6.1+) removes the connection and exception plumbing, but I still write the SQL and map rows myself.
```java
long count = jdbcClient.sql("SELECT count(*) FROM products")
        .query(Long.class)
        .single();
```

- **ORM** means **Object-Relational Mapping**: a class maps to a table, an object maps to a row, and a field maps to a column. With JPA I describe that mapping once with annotations, and the provider writes the `INSERT`/`UPDATE`/`SELECT` for me.
```java
@Entity
@Table(name = "products")
public class Product {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
}
```

- **JPA is the spec, Hibernate is the provider**. My code imports only `jakarta.persistence.*` and uses the **`EntityManager`**, and Hibernate does the actual work behind it. Spring Boot picks **Hibernate by default** when I add the JPA starter.
```java
Product p = entityManager.find(Product.class, 1L);
```

- **Spring Data JPA** turns an interface into a working **repository bean**. `JpaRepository` gives `save`, `findById`, `findAll`, paging and sorting, and **derived queries** are generated from the method name.
```java
public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findByNameContainingIgnoreCase(String name);
}
```

- **Spring Boot wires the whole stack**: `spring-boot-starter-data-jpa` brings Hibernate, the **HikariCP** connection pool and Spring JDBC. I only set the **datasource** properties, and Boot creates the `DataSource`, `EntityManagerFactory` and transaction manager.
```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/shoplite
    username: shoplite
    password: shoplite
```

- **What changed**: since **Spring Boot 3**, JPA lives in the **`jakarta.persistence`** package instead of `javax.persistence`, because Java EE moved to the Eclipse Foundation as **Jakarta EE**. Old tutorials with `javax.persistence` imports don't compile on Boot 3+.

**Follow-ups:**

### Q: When would you use plain JDBC (JdbcClient) instead of JPA?
- For **reports, aggregates and complex SQL** (window functions, CTEs) where an entity model doesn't fit, and for **bulk operations** where loading entities one by one is too slow.

- Both can live in the **same app**: they share the same `DataSource` and the same **`@Transactional` transaction**, so I use JPA for the domain model and `JdbcClient` for the heavy read queries.

---

### Q: Can you swap Hibernate for another JPA provider?
- In theory yes, because code written against the JPA spec runs on any provider, such as **EclipseLink**. In practice it's rare, because most real projects use some **Hibernate-specific features** (like `@BatchSize` or Hibernate properties).

---

### Q: Is Spring Data JPA an ORM?
- No. Spring Data JPA does **no mapping itself**: it's a **repository abstraction** that generates query code and delegates everything to JPA, which means to Hibernate.

- There's also **Spring Data JDBC**, a lighter option that maps aggregates straight to tables over JDBC, with **no lazy loading** and **no persistence context**. It's simpler and more predictable, but has fewer features than JPA.

## JPA 2 — Entity states (transient, managed, detached, removed)

**Answer:**
- An entity is always in one of **four states**, depending on its relationship with the **persistence context**, which is the set of entities Hibernate is currently tracking for one transaction. **Transient** means it's a plain new object that Hibernate doesn't know about, and **managed** means it's tracked, so any change I make is saved automatically at flush.

- **Detached** means it was managed, but the persistence context has closed, so it still has an id but changes are **no longer tracked**. **Removed** means I called `remove()` on a managed entity, and Hibernate will run the `DELETE` at flush or commit.

- In a Spring app, the persistence context lives as long as the **transaction**. Entities I load inside a `@Transactional` method are managed, and once the method returns they become **detached**.

**Key points:**
- **Transient → managed**: calling `persist()` (or Spring Data's `save()` on a new entity) makes a new object managed. With `IDENTITY` ids the `INSERT` runs immediately, because the database has to generate the id.
```java
Product p = new Product("Keyboard", price); // transient: no id, not tracked
productRepository.save(p);                  // managed: id assigned
```

- **Loading also gives managed entities**: anything returned by `find()`, `findById()` or a query is managed for the rest of the transaction. Changing it is enough; at commit **dirty checking** spots the change and runs the `UPDATE` without a `save()` call.
```java
@Transactional
public void reprice(Long id, BigDecimal price) {
    Product p = productRepository.findById(id).orElseThrow(); // managed
    p.update(p.getName(), price);                             // UPDATE at commit
}
```

- **Managed → detached** happens when the transaction ends, or on `entityManager.detach(p)` or `clear()`. A detached entity keeps its data and id, but changing it does **nothing in the database**, and touching a lazy relationship throws `LazyInitializationException`.

- **Detached → managed again** happens with **`merge()`**: it copies the detached object's state onto a managed instance and **returns that managed copy**. The object I passed in stays detached, so I must use the returned one.
```java
Product managed = entityManager.merge(detachedProduct);
```

- **Managed → removed**: `remove()` only works on a **managed** entity. That's why Spring Data's `deleteById()` first loads the entity and then removes it, and the `DELETE` is sent at flush or commit.

- **Lifecycle callbacks** let me hook into these transitions: `@PrePersist`, `@PostPersist`, `@PostLoad`, `@PreUpdate`, `@PostUpdate`, `@PreRemove`, `@PostRemove`. I put them on the entity or in a separate class registered with `@EntityListeners`.
```java
@Entity
@EntityListeners(ProductLifecycleListener.class)
public class Product { ... }
```

**Follow-ups:**

### Q: What happens if you change a detached entity?
- Nothing reaches the database, because no persistence context is tracking it. The change only lives in that Java object.

- To save it, I either **load the entity inside a transaction and change the managed copy** (preferred in services), or call `merge()` with the detached object.

---

### Q: Can you call persist() on a detached entity?
- No. Hibernate sees it already has an id and throws **"detached entity passed to persist"** (`PersistentObjectException`, or `EntityExistsException` in plain JPA). `persist()` is only for new, transient objects; detached ones need `merge()`.

---

### Q: How does an entity become detached in a typical Spring Boot app?
- Most often the **`@Transactional` service method returns**, and the entity is passed to the controller after the persistence context has closed. That's normal, and it's why services should return **DTOs** or have everything they need already loaded.

- It also happens on `entityManager.clear()` or `detach()`, and when an entity is **serialized**, for example cached or stored in an HTTP session.

## JPA 3 — Persistence context and dirty checking

**Answer:**
- The **persistence context** is the set of **managed entities** that one `EntityManager` is tracking, each stored by its type and id. In Spring there's **one per transaction**: it opens when the `@Transactional` method starts and closes when it ends.

- It works as a **first-level cache**: if I load the same row twice in one transaction, Hibernate runs the SQL once and gives me **the same Java object** both times. This is also called the **identity guarantee**.

- **Dirty checking** is how changes get saved without calling `save()`. When Hibernate loads an entity, it keeps a **snapshot** of its original values, and at **flush** it compares every managed entity with its snapshot and runs an `UPDATE` only for the ones that changed.

**Key points:**
- **Same row, same object**: `findById` checks the persistence context first and only queries the database on a miss. Inside one transaction, two lookups of the same id give one `SELECT` and identical instances.
```java
@Transactional
void check(Long id) {
    Product a = productRepository.findById(id).orElseThrow(); // SELECT
    Product b = productRepository.findById(id).orElseThrow(); // no SQL
    assert a == b;
}
```

- **Transaction-scoped**: Spring injects a **shared `EntityManager` proxy** that connects to the persistence context of the current transaction. Without a transaction, every repository call gets its own short-lived context, so entities come back already detached.

- **Dirty checking replaces `save()` for updates**: I load a managed entity, change it, and the `UPDATE` happens at commit. Calling `save()` on an already managed entity does nothing extra.
```java
@Transactional
public void changePrice(Long id, BigDecimal price) {
    productRepository.findById(id).orElseThrow().changePrice(price); // UPDATE at commit
}
```

- **Only changed entities are written**: if the new value equals the snapshot, no SQL runs. By default Hibernate updates **all columns** of a changed entity, so the statement can be reused; **`@DynamicUpdate`** makes it update only the changed columns.

- **All changes are written at flush, in one transaction**: if anything throws before commit, the transaction rolls back and **none** of the changes reach the database. That makes a multi-entity update all-or-nothing for free.

- **Dirty checking has a cost**: snapshots double the memory per entity, and flush compares every managed entity. For read-only work, use **`@Transactional(readOnly = true)`** so Hibernate skips snapshots. In big batch loops, `flush()` and `clear()` regularly so the context doesn't keep growing.

**Follow-ups:**

### Q: Is the first-level cache shared between transactions or users?
- No. It belongs to **one transaction** and is thrown away at the end, so there's nothing to keep in sync and no stale-data risk between users.

- A cache shared across transactions is the **second-level (L2) cache**, which is optional and must be configured explicitly (JPA 18).

---

### Q: Why was my entity updated even though I never called save()?
- Because it was **managed**: I changed a field inside a transaction, and dirty checking found the change at flush. This surprises people when they "temporarily" change an entity, for example to format a value for a response.

- To avoid it, I don't change entities just to build output. Instead, I map to a **DTO**, or use a read-only transaction.

---

### Q: Does a JPQL query also use the first-level cache?
- Not for the lookup: a query **always runs SQL**, because Hibernate can't know which rows match without asking the database. Only `find()`/`findById()` by id can skip the database.

- But for each row the query returns, Hibernate **reuses the instance already in the context**, so the identity guarantee still holds. It doesn't overwrite that object with the row data, so changes I made earlier in the transaction are not lost.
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
- **`persist()`** is for a **new** object: it makes **that same instance** managed, and the `INSERT` runs at flush (or right away with `IDENTITY` ids). **`merge()`** is for a **detached** object: it copies its state onto a managed instance, loading it with a `SELECT` if needed, and **returns that managed copy**, while the object I passed in stays detached.

- Spring Data's **`save()`** simply chooses between the two: if the entity **looks new**, it calls `persist()`, otherwise `merge()`. "New" normally means the **id is null**, so entities whose id I assign myself (like a UUID) are treated as existing and get an extra `SELECT`.

- **`findById()`** loads the real entity (from the persistence context or with a `SELECT`) and returns an `Optional`. **`getReferenceById()`** returns a **lazy proxy** that only knows the id, without any SQL, which is ideal for setting a foreign key like `review.setProduct(...)` without loading the product.

**Key points:**
- **persist keeps the instance**: after `persist(p)`, `p` itself is managed and gets its id. Calling it on a detached entity (one with an id) throws "detached entity passed to persist".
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

- **How "new" is decided**: an entity is new if its **id is null** (or `0` for a primitive id). If it has a **`@Version` field of a wrapper type**, a null version means new instead, and an entity can also decide for itself by implementing **`Persistable.isNew()`**.

- **Assigned-id gotcha**: with `@Id UUID id = UUID.randomUUID()`, `save()` sees a non-null id, calls `merge()`, and Hibernate runs a pointless `SELECT` before the `INSERT`. Adding **`@Version private Long version;`** (or `Persistable`) fixes it, so `save()` persists directly.

- **`getReferenceById()` gives a proxy**: no SQL runs until I touch a field other than the id. It replaced the old **`getOne()`/`getById()`**, which are deprecated.
```java
Product product = productRepository.getReferenceById(productId);   // no SELECT
reviewRepository.save(new ProductReview(product, rating, comment)); // INSERT with product_id
```

**Follow-ups:**

### Q: When should you use getReferenceById instead of findById?
- Use **`getReferenceById()`** when I only need the entity **as a foreign key**, for example linking an order item to a product, because it saves a `SELECT`. Use **`findById()`** when I need the data, or need a clean **404** when the row doesn't exist.

- The trade-off: a proxy for a missing id doesn't fail right away. It fails later, either with **`EntityNotFoundException`** when I touch a field, or with a **foreign-key violation** at insert.

---

### Q: What's the difference between save() and saveAndFlush()?
- `save()` only queues the change, and the SQL runs at flush (usually at commit). **`saveAndFlush()`** forces the SQL **immediately**, so database errors like a unique-constraint violation show up on that line instead of at commit.

- I use `saveAndFlush()` only when I need that early error or need the database to have the row before the next step. Otherwise it just adds extra round trips.

---

### Q: Do you need to call save() to update an entity?
- Not if it's **managed**: inside a transaction, dirty checking writes the change at commit (JPA 3). `save()` is needed for **new** entities, and for **detached** ones, where it does a `merge()`.

## JPA 5 — Flush timing and flush modes

**Answer:**
- **Flush** means Hibernate sends its pending `INSERT`, `UPDATE` and `DELETE` statements to the database. It is **not a commit**: the SQL runs inside the open transaction, other transactions still can't see the changes, and a rollback still undoes them.

- With the default flush mode, **AUTO**, Hibernate flushes at **commit**, **before a query** whose results could be affected by pending changes, and when I call **`flush()`** (or `saveAndFlush()`) myself. `IDENTITY` inserts are the exception: they run immediately, because the database has to generate the id.

- The other modes are **COMMIT**, which only flushes at commit, so queries in between can see old data, and Hibernate's **MANUAL**, which only flushes when I call `flush()`. Spring uses MANUAL for **`@Transactional(readOnly = true)`**.

**Key points:**
- **Flush is not commit**: after `flush()` the `UPDATE` has run, but it can still be rolled back. Only **commit** makes it permanent and visible to other transactions.
```java
@Transactional
public void reprice(Long id, BigDecimal price) {
    productRepository.findById(id).orElseThrow().changePrice(price);
    productRepository.flush(); // UPDATE sent now
    throw new IllegalStateException("boom"); // rollback: the UPDATE is undone
}
```

- **AUTO flushes before queries that need it**: before a JPQL query, Hibernate checks whether any pending change touches the tables the query reads, and flushes first if so. That's why a query in the same transaction always sees my earlier changes.
```java
product.changePrice(new BigDecimal("10.00"));
long cheap = productRepository.countByPriceLessThan(new BigDecimal("20.00"));
// SQL order: UPDATE products ..., then SELECT count(*) ...
```

- **SQL that bypasses Hibernate isn't covered**: a `JdbcClient`/`JdbcTemplate` query runs in the same transaction, but Hibernate doesn't know about it, so **no auto-flush** happens and it reads the **old values**. I call `flush()` before mixing JPA writes with plain JDBC reads.
```java
products.forEach(p -> p.changePrice(newPrice));
productRepository.flush();                 // push the UPDATEs first
ProductCatalogStats stats = statsQuery.catalogStats(); // JdbcClient now sees new prices
```

- **When to flush manually**: to see **database errors early** (a unique or foreign-key violation on that line instead of at commit), before **plain JDBC** or stored procedure calls, and in **batch loops** together with `clear()` to keep memory flat.

- **COMMIT mode** delays every flush to commit. It saves work in long transactions with many queries, but those queries may return **stale** results, so it's rarely used.
```java
entityManager.setFlushMode(FlushModeType.COMMIT);
```

- **readOnly transactions use MANUAL**: Spring also marks the loaded entities read-only, so changes made in a `readOnly = true` method are **silently ignored**. No error and no `UPDATE`, just nothing saved.

**Follow-ups:**

### Q: Does flush() commit the transaction?
- No. Flush only **sends the SQL**: the rows are changed and locked inside my transaction, but nothing is permanent until **commit**, and a rollback still undoes everything.

---

### Q: Why did my JdbcTemplate query not see the entity I just changed?
- Because the change was still **pending in the persistence context**, and plain JDBC queries don't trigger Hibernate's auto-flush. Calling `entityManager.flush()` (or `saveAndFlush()`) before the JDBC query fixes it.

---

### Q: What happens if you change an entity inside a readOnly transaction?
- Nothing reaches the database. The flush mode is **MANUAL** and the entities are loaded **read-only**, so dirty checking skips them.

- That's why a write method in a class marked `@Transactional(readOnly = true)` needs its own plain **`@Transactional`**.
