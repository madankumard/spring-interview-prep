# Spring Data JPA — Notes (part 2)

## JPA 19 — Repository hierarchy (CrudRepository, ListCrudRepository, JpaRepository)

**Answer:**
- Spring Data repositories form a **hierarchy of interfaces**, and you pick the one that exposes the methods you need. **`Repository<T, ID>`** is an empty **marker** interface. **`CrudRepository`** adds `save`, `findById`, `findAll`, `count` and `delete`, and **`ListCrudRepository`** is the same but returns `List` instead of `Iterable`.

- **`PagingAndSortingRepository`** adds `findAll(Sort)` and `findAll(Pageable)`. **`JpaRepository`** combines the List variants of CRUD and paging with **JPA-specific** methods such as `flush`, `saveAndFlush`, `deleteAllInBatch` and `getReferenceById`.

- At startup Spring Data creates a **proxy** for every repository interface, and it's backed by **`SimpleJpaRepository`**. In real code I extend `JpaRepository` by default. When an aggregate shouldn't expose deletes or saves, I extend a **narrower custom base interface** marked with `@NoRepositoryBean`.

**Key points:**
- **The hierarchy (Spring Data 3+)**:
```
Repository<T, ID>                         (marker, no methods)
 ├─ CrudRepository        → ListCrudRepository                 (save, findById, findAll, delete, count)
 └─ PagingAndSortingRepository → ListPagingAndSortingRepository (findAll(Sort), findAll(Pageable))
JpaRepository extends ListCrudRepository, ListPagingAndSortingRepository, QueryByExampleExecutor
      + flush, saveAndFlush, saveAllAndFlush, deleteAllInBatch, getReferenceById
```

- **What changed in Spring Data 3**: the `List*` variants were added, so you no longer need to convert `Iterable` results. Also, **`PagingAndSortingRepository` no longer extends `CrudRepository`**, so a paging-only repository has no `save`, and you combine both interfaces yourself when you need them.

- **JPA-only extras in `JpaRepository`**:
  - **`getReferenceById`** returns a **lazy proxy** without a SELECT, which is useful for setting a foreign key. It replaces the deprecated `getOne` and `getById`.
  - **`deleteAllInBatch`** runs a single `DELETE` with no entity loading and no cascades.
  - **`flush`** pushes pending changes to the database.
```java
Product product = productRepository.getReferenceById(productId); // no SELECT
review = new ProductReview(product, 5, "Great");                  // only the FK is needed
```

- **Narrow repositories with `@NoRepositoryBean`**: declare only the methods you want, copying their signatures from `CrudRepository`, and Spring Data still implements them. `@NoRepositoryBean` tells Spring **not to create a bean** for the base interface itself.
```java
@NoRepositoryBean
public interface ReadOnlyRepository<T, ID> extends Repository<T, ID> {
    Optional<T> findById(ID id);
    boolean existsById(ID id);
}
public interface OrderItemRepository extends ReadOnlyRepository<OrderItem, Long> { ... }
```

- **Built-in transactions and exception translation**: `SimpleJpaRepository` is annotated **`@Transactional(readOnly = true)`** at class level, and its write methods override that with `@Transactional`. Repository proxies also translate JPA exceptions into Spring's **`DataAccessException`** hierarchy. You don't put `@Repository` on the interface, because Spring Data already detects it.

**Follow-ups:**

### Q: Which interface should I extend — CrudRepository or JpaRepository?
- **`JpaRepository`** is the usual default in a JPA app: it returns `List`, supports paging and adds flush and batch-delete helpers. The downside is that it ties the interface to JPA and exposes **every** method, including `deleteAll()`.

- I extend **`ListCrudRepository`** or a custom narrow base when the API should be small. Examples are a read-only repository, an aggregate child that must only change through its parent, or code that should stay store-agnostic, for instance if it might move to MongoDB or JDBC.

---

### Q: Why can an interface without an implementation work at all?
- At startup, Spring Data scans for interfaces that extend `Repository`, and for each one it creates a **JDK dynamic proxy**. CRUD calls are routed to `SimpleJpaRepository`, **derived query methods** are parsed from the method name, and `@Query` methods run the given JPQL.

- So the interface is only a contract, and the implementation is generated. Custom logic can still be added through a **fragment** implementation (JPA 24).

---

### Q: What is the difference between findById and getReferenceById?
- **`findById`** hits the database, or the L1 cache, right away, and returns `Optional.empty()` if the row doesn't exist. **`getReferenceById`** returns an **uninitialized proxy** with only the id set, and runs no SQL until you access another field.

- If the row doesn't exist, the proxy throws **`EntityNotFoundException`** when it's first used, or the foreign key fails on insert. I use `getReferenceById` only when I just need the association and the id is known to be valid.

---

### Q: What does save() actually do?
- `save` checks whether the entity is **new**. A new entity, with a null id or a null `@Version`, goes to `em.persist`. Otherwise it goes to **`em.merge`**, which may run a SELECT first and returns a **different managed instance**, so always use the return value.

- For entities that are already managed in a transaction, calling `save` isn't needed at all, because **dirty checking** writes the changes at flush.

## JPA 20 — Derived queries vs @Query (JPQL / native)

**Answer:**
- **Derived queries** are built by Spring Data from the **method name**, for example `findByCustomerEmailOrderByPlacedAtDesc`. They're quick and type-checked at startup, and great for **simple filters** with one to three conditions.

- **`@Query` with JPQL** is for anything more: **joins, fetch joins, aggregates, constructor expressions** or names that would get unreadable. JPQL works on **entities and fields**, so it stays database-independent and is validated against the mapping.

- **Native queries** (`nativeQuery = true` or `@NativeQuery`) run **plain SQL** for **database-specific features** such as window functions, `ILIKE`, JSON operators, full-text search or hand-tuned reports. The cost is that they aren't portable, aren't checked against entities, and need projections by **column alias**.

**Key points:**
- **Derived query keywords**: the prefix (`find`, `exists`, `count`, `delete`) plus `By`, then properties joined with `And`/`Or`. Conditions include `Between`, `LessThan`, `Like`, `Containing`, `IgnoreCase`, `In` and `IsNull`, followed by `OrderBy...`. **`Top`/`First`** limit the result size.
```java
List<Order> findByStatusAndPlacedAtAfterOrderByPlacedAtDesc(OrderStatus status, Instant after);
boolean existsByCustomerEmail(String email);
List<OrderItem> findTop20ByProductIdOrderByIdDesc(Long productId);
```

- **Startup validation**: derived method names are parsed when the app starts, so a typo like `findByEmial` **fails the startup**. `@Query` JPQL is also parsed early, so unknown entities or fields fail fast. **Native SQL** is only checked by the database when it **runs**.

- **JPQL `@Query`**: use **named parameters** (`:email`), which bind by method parameter name when compiled with `-parameters` (Boot does this). Text blocks keep long queries readable.
```java
@Query("""
    select o from Order o left join fetch o.items i left join fetch i.product
    where o.customerEmail = :email order by o.placedAt desc
    """)
List<Order> findWithItemsByCustomerEmail(String email);
```

- **Native query with an interface projection**: map columns by **alias** to getter names. For paging, provide a **`countQuery`**, because Spring Data can't reliably derive one from arbitrary SQL.
```java
public interface TopSellingProduct { Long getProductId(); String getName(); Long getUnitsSold(); }

@NativeQuery("""
    select p.id as productId, p.name as name, sum(i.quantity) as unitsSold
    from order_items i join products p on p.id = i.product_id
    group by p.id, p.name order by unitsSold desc limit :limit
    """)
List<TopSellingProduct> findTopSelling(int limit);
```

- **Never concatenate input into a query**: always use **bind parameters** (`:name` or `?1`). Concatenating strings into JPQL or SQL opens **SQL injection**, and it also prevents statement caching.

**Follow-ups:**

### Q: When does a derived query become a bad idea?
- When the method name gets **long and hard to read**, such as `findByStatusAndCustomerEmailAndPlacedAtBetweenOrderByPlacedAtDesc`, or when you need joins, aggregates or fetch joins. At that point a short method name with `@Query` is clearer.

- For **optional or dynamic filters**, where any combination of fields might be set, neither fits well. **Specifications** or **Querydsl** (JPA 22) build the query at runtime.

---

### Q: JPQL vs native SQL — how do you choose?
- I default to **JPQL**, because it uses the entity model, survives column renames in the mapping, returns **managed entities** and works with fetch joins and the L2 cache. It's also portable across databases.

- I switch to **native SQL** only when I need something JPQL can't express or a query the DBA tuned, usually for **reports and projections**. I keep those queries in the repository with integration tests against the real database, since only running them validates them.

---

### Q: Are native query results managed entities?
- It depends on the **return type**. If the query returns an **interface projection, a record, `Object[]` or a scalar**, the results are **plain values**, so changing them updates nothing. That's the usual case for native report queries.

- If it returns an **entity type** and selects **all its columns**, Hibernate maps each row to a **managed entity** in the persistence context, just like `findById`. Dirty checking then works, and if that id is already in the L1 cache, Hibernate returns the **existing instance**. Missing columns cause a mapping error, and associations stay **lazy**, because native SQL can't fetch-join into them.
```java
@NativeQuery("select p.* from products p where p.name ilike :pattern")
List<Product> searchByName(String pattern);   // managed Products
```

- Before running a native query, Hibernate **flushes pending changes**, because it can't know which tables the SQL touches. A **native `@Modifying` update** bypasses managed entities just like a JPQL bulk update, and in Hibernate it also **evicts the whole L2 cache**.

---

### Q: Are JPQL results always managed?
- No. The same rule applies as for native queries: what decides it is **what you select**, not the query language. Selecting **entities** (`select o from Order o`, including `join fetch` children) gives **managed** objects with dirty checking and L1 identity.

- Selecting **fields, aggregates or DTOs** gives **plain data**. Examples are `select new OrderSummary(...)`, interface projections and `select count(o)`. In a mixed select like `select o, count(i) ...`, the `Order` is managed and the count is a plain `Long`.

- The real differences are elsewhere. JPQL uses **entities and fields**, supports **fetch joins** and is **validated at startup**. Native SQL uses **tables and columns**, can't fetch into associations and is checked only when it runs.

---

### Q: What are @NamedQuery and @NativeQuery?
- **`@NamedQuery`** defines JPQL on the entity class with a name, and Spring Data uses it when the repository method name matches `Entity.methodName`. It's an older style, and today `@Query` on the repository method is preferred because the query sits next to its usage.

- **`@NativeQuery`** (Spring Data JPA 3.4+) is a shortcut for `@Query(value = "...", nativeQuery = true)`. It reads better and also supports `sqlResultSetMapping`.
