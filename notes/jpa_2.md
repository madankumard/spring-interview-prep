# Spring Data JPA — Notes (part 2)

## JPA 19 — Repository hierarchy (CrudRepository, ListCrudRepository, JpaRepository)

**Answer:**
- Spring Data repositories form a **hierarchy of interfaces**, and you pick the one that exposes the methods you need.
  - **`Repository<T, ID>`** is an empty **marker** interface.
  - **`CrudRepository`** adds `save`, `findById`, `findAll`, `count` and `delete`, and **`ListCrudRepository`** is the same but returns `List` instead of `Iterable`.

- **`PagingAndSortingRepository`** adds `findAll(Sort)` and `findAll(Pageable)`.
  - **`JpaRepository`** combines the List variants of CRUD and paging with **JPA-specific** methods such as `flush`, `saveAndFlush`, `deleteAllInBatch` and `getReferenceById`.

- At startup Spring Data creates a **proxy** for every repository interface, and it's backed by **`SimpleJpaRepository`**.
  - In real code I extend `JpaRepository` by default.
  - When an aggregate shouldn't expose deletes or saves, I extend a **narrower custom base interface** marked with `@NoRepositoryBean`.

**Key points:**
- **The hierarchy (Spring Data 3+)**:
```
Repository<T, ID>                         (marker, no methods)
 ├─ CrudRepository        → ListCrudRepository                 (save, findById, findAll, delete, count)
 └─ PagingAndSortingRepository → ListPagingAndSortingRepository (findAll(Sort), findAll(Pageable))
JpaRepository extends ListCrudRepository, ListPagingAndSortingRepository, QueryByExampleExecutor
      + flush, saveAndFlush, saveAllAndFlush, deleteAllInBatch, getReferenceById
```

- **What changed in Spring Data 3**:
  - The `List*` variants were added, so you no longer need to convert `Iterable` results.
  - Also, **`PagingAndSortingRepository` no longer extends `CrudRepository`**, so a paging-only repository has no `save`, and you combine both interfaces yourself when you need them.

- **JPA-only extras in `JpaRepository`**:
  - **`getReferenceById`** returns a **lazy proxy** without a SELECT, which is useful for setting a foreign key. It replaces the deprecated `getOne` and `getById`.
  - **`deleteAllInBatch`** runs a single `DELETE` with no entity loading and no cascades.
  - **`flush`** pushes pending changes to the database.
```java
Product product = productRepository.getReferenceById(productId); // no SELECT
review = new ProductReview(product, 5, "Great");                  // only the FK is needed
```

- **Narrow repositories with `@NoRepositoryBean`**:
  - Declare only the methods you want, copying their signatures from `CrudRepository`, and Spring Data still implements them.
  - `@NoRepositoryBean` tells Spring **not to create a bean** for the base interface itself.
```java
@NoRepositoryBean
public interface ReadOnlyRepository<T, ID> extends Repository<T, ID> {
    Optional<T> findById(ID id);
    boolean existsById(ID id);
}
public interface OrderItemRepository extends ReadOnlyRepository<OrderItem, Long> { ... }
```

- **Built-in transactions and exception translation**:
  - `SimpleJpaRepository` is annotated **`@Transactional(readOnly = true)`** at class level, and its write methods override that with `@Transactional`.
  - Repository proxies also translate JPA exceptions into Spring's **`DataAccessException`** hierarchy.
  - You don't put `@Repository` on the interface, because Spring Data already detects it.

**Follow-ups:**

### Q: Which interface should I extend — CrudRepository or JpaRepository?
- **`JpaRepository`** is the usual default in a JPA app: it returns `List`, supports paging and adds flush and batch-delete helpers.
  - The downside is that it ties the interface to JPA and exposes **every** method, including `deleteAll()`.

- I extend **`ListCrudRepository`** or a custom narrow base when the API should be small.
  - Examples are a read-only repository, an aggregate child that must only change through its parent, or code that should stay store-agnostic, for instance if it might move to MongoDB or JDBC.

---

### Q: Why can an interface without an implementation work at all?
- At startup, Spring Data scans for interfaces that extend `Repository`, and for each one it creates a **JDK dynamic proxy**.
  - CRUD calls are routed to `SimpleJpaRepository`, **derived query methods** are parsed from the method name, and `@Query` methods run the given JPQL.

- So the interface is only a contract, and the implementation is generated.
  - Custom logic can still be added through a **fragment** implementation (JPA 24).

---

### Q: What is the difference between findById and getReferenceById?
- **`findById`** hits the database, or the L1 cache, right away, and returns `Optional.empty()` if the row doesn't exist.
  - **`getReferenceById`** returns an **uninitialized proxy** with only the id set, and runs no SQL until you access another field.

- If the row doesn't exist, the proxy throws **`EntityNotFoundException`** when it's first used, or the foreign key fails on insert.
  - I use `getReferenceById` only when I just need the association and the id is known to be valid.

---

### Q: What does save() actually do?
- `save` checks whether the entity is **new**.
  - A new entity, with a null id or a null `@Version`, goes to `em.persist`.
  - Otherwise it goes to **`em.merge`**, which may run a SELECT first and returns a **different managed instance**, so always use the return value.

- For entities that are already managed in a transaction, calling `save` isn't needed at all, because **dirty checking** writes the changes at flush.

## JPA 20 — Derived queries vs @Query (JPQL / native)

**Answer:**
- **Derived queries** are built by Spring Data from the **method name**, for example `findByCustomerEmailOrderByPlacedAtDesc`.
  - They're quick and type-checked at startup, and great for **simple filters** with one to three conditions.

- **`@Query` with JPQL** is for anything more: **joins, fetch joins, aggregates, constructor expressions** or names that would get unreadable.
  - JPQL works on **entities and fields**, so it stays database-independent and is validated against the mapping.

- **Native queries** (`nativeQuery = true` or `@NativeQuery`) run **plain SQL** for **database-specific features** such as window functions, `ILIKE`, JSON operators, full-text search or hand-tuned reports.
  - The cost is that they aren't portable, aren't checked against entities, and need projections by **column alias**.

**Key points:**
- **Derived query keywords**:
  - The prefix (`find`, `exists`, `count`, `delete`) plus `By`, then properties joined with `And`/`Or`.
  - Conditions include `Between`, `LessThan`, `Like`, `Containing`, `IgnoreCase`, `In` and `IsNull`, followed by `OrderBy...`.
  - **`Top`/`First`** limit the result size.
```java
List<Order> findByStatusAndPlacedAtAfterOrderByPlacedAtDesc(OrderStatus status, Instant after);
boolean existsByCustomerEmail(String email);
List<OrderItem> findTop20ByProductIdOrderByIdDesc(Long productId);
```

- **Startup validation**:
  - Derived method names are parsed when the app starts, so a typo like `findByEmial` **fails the startup**.
  - `@Query` JPQL is also parsed early, so unknown entities or fields fail fast.
  - **Native SQL** is only checked by the database when it **runs**.

- **JPQL `@Query`**:
  - Use **named parameters** (`:email`), which bind by method parameter name when compiled with `-parameters` (Boot does this).
  - Text blocks keep long queries readable.
```java
@Query("""
    select o from Order o left join fetch o.items i left join fetch i.product
    where o.customerEmail = :email order by o.placedAt desc
    """)
List<Order> findWithItemsByCustomerEmail(String email);
```

- **Native query with an interface projection**:
  - Map columns by **alias** to getter names.
  - For paging, provide a **`countQuery`**, because Spring Data can't reliably derive one from arbitrary SQL.
```java
public interface TopSellingProduct { Long getProductId(); String getName(); Long getUnitsSold(); }

@NativeQuery("""
    select p.id as productId, p.name as name, sum(i.quantity) as unitsSold
    from order_items i join products p on p.id = i.product_id
    group by p.id, p.name order by unitsSold desc limit :limit
    """)
List<TopSellingProduct> findTopSelling(int limit);
```

- **Never concatenate input into a query**:
  - Always use **bind parameters** (`:name` or `?1`).
  - Concatenating strings into JPQL or SQL opens **SQL injection**, and it also prevents statement caching.

**Follow-ups:**

### Q: When does a derived query become a bad idea?
- When the method name gets **long and hard to read**, such as `findByStatusAndCustomerEmailAndPlacedAtBetweenOrderByPlacedAtDesc`, or when you need joins, aggregates or fetch joins.
  - At that point a short method name with `@Query` is clearer.

- For **optional or dynamic filters**, where any combination of fields might be set, neither fits well.
  - **Specifications** or **Querydsl** (JPA 22) build the query at runtime.

---

### Q: JPQL vs native SQL — how do you choose?
- I default to **JPQL**, because it uses the entity model, survives column renames in the mapping, returns **managed entities** and works with fetch joins and the L2 cache.
  - It's also portable across databases.

- I switch to **native SQL** only when I need something JPQL can't express or a query the DBA tuned, usually for **reports and projections**.
  - I keep those queries in the repository with integration tests against the real database, since only running them validates them.

---

### Q: Are native query results managed entities?
- It depends on the **return type**.
  - If the query returns an **interface projection, a record, `Object[]` or a scalar**, the results are **plain values**, so changing them updates nothing.
  - That's the usual case for native report queries.

- If it returns an **entity type** and selects **all its columns**, Hibernate maps each row to a **managed entity** in the persistence context, just like `findById`.
  - Dirty checking then works, and if that id is already in the L1 cache, Hibernate returns the **existing instance**.
  - Missing columns cause a mapping error, and associations stay **lazy**, because native SQL can't fetch-join into them.
```java
@NativeQuery("select p.* from products p where p.name ilike :pattern")
List<Product> searchByName(String pattern);   // managed Products
```

- Before running a native query, Hibernate **flushes pending changes**, because it can't know which tables the SQL touches.
  - A **native `@Modifying` update** bypasses managed entities just like a JPQL bulk update, and in Hibernate it also **evicts the whole L2 cache**.

---

### Q: Are JPQL results always managed?
- No.
  - The same rule applies as for native queries: what decides it is **what you select**, not the query language.
  - Selecting **entities** (`select o from Order o`, including `join fetch` children) gives **managed** objects with dirty checking and L1 identity.

- Selecting **fields, aggregates or DTOs** gives **plain data**.
  - Examples are `select new OrderSummary(...)`, interface projections and `select count(o)`.
  - In a mixed select like `select o, count(i) ...`, the `Order` is managed and the count is a plain `Long`.

- The real differences are elsewhere.
  - JPQL uses **entities and fields**, supports **fetch joins** and is **validated at startup**.
  - Native SQL uses **tables and columns**, can't fetch into associations and is checked only when it runs.

---

### Q: What are @NamedQuery and @NativeQuery?
- **`@NamedQuery`** defines JPQL on the entity class with a name, and Spring Data uses it when the repository method name matches `Entity.methodName`.
  - It's an older style, and today `@Query` on the repository method is preferred because the query sits next to its usage.

- **`@NativeQuery`** (Spring Data JPA 3.4+) is a shortcut for `@Query(value = "...", nativeQuery = true)`.
  - It reads better and also supports `sqlResultSetMapping`.

## JPA 21 — @Modifying and clearAutomatically

**Answer:**
- **`@Modifying`** marks a `@Query` method as a **write statement** (`update`, `delete` or native `insert`) rather than a select.
  - Spring Data then calls `executeUpdate()` and returns the **number of affected rows**.
  - Without the annotation, the method fails because Spring tries to read a result set.

- These **bulk statements go straight to the database** and skip the persistence context.
  - Entities already loaded in the transaction keep their **old values**, and pending changes in memory may not be written yet.

- **`flushAutomatically = true`** writes pending changes **before** the statement runs, and **`clearAutomatically = true`** empties the persistence context **after** it, so later reads load fresh data.
  - I usually set both on bulk updates.

**Key points:**
- **Basic usage**:
  - A write needs **`@Modifying`** and an active **transaction**.
  - Without a transaction, you get `TransactionRequiredException`.
  - The return type is `int` (the row count) or `void`.
```java
@Modifying(flushAutomatically = true, clearAutomatically = true)
@Query("update Product p set p.price = round(p.price * :factor, 2) where lower(p.name) like lower(concat('%', :name, '%'))")
int adjustPrices(String name, BigDecimal factor);
```

- **The stale-read problem**:
  - Here, `p` was loaded before the update and is still in the L1 cache.
  - Without a clear, `findById` returns the **same managed object** with the old price, even though the database has the new one.
```java
Product p = repo.findById(1L).orElseThrow();   // price 100, now managed
repo.adjustPrices("lamp", new BigDecimal("1.10"));
repo.findById(1L).get().getPrice();            // 100 without clear, 110 with clearAutomatically
```

- **Why flush first**:
  - A pending dirty change (say a new name) is still in memory when the bulk update runs.
  - With `clearAutomatically` but **no flush**, the clear **discards that unsaved change** silently.
  - `flushAutomatically` writes it before the bulk statement.
  - Hibernate's default AUTO flush mode often flushes before queries on the same table anyway, but setting it explicitly makes the intent clear.

- **What bulk statements skip**:
  - **Entity listeners and callbacks** (`@PreUpdate`), so auditing such as `@LastModifiedDate` isn't applied.
  - **Cascades** and **orphan removal**.
  - The **`@Version` increment**, so increase it yourself if you use optimistic locking.

  Hibernate does **evict the affected L2 cache region** after the statement.
```java
@Modifying
@Query("update Order o set o.status = :status, o.version = o.version + 1 where o.id in :ids")
int updateStatus(List<Long> ids, OrderStatus status);
```

- **Derived `deleteBy...` vs bulk delete**:
  - A derived `deleteByCustomerEmail` **loads each entity** and calls `remove`, so cascades and listeners run, but it costs one statement per row.
  - An `@Modifying @Query("delete from Order o where ...")` runs **one DELETE** and skips cascades, so child rows must be deleted first or by `ON DELETE CASCADE` in the database.

**Follow-ups:**

### Q: What happens if you forget @Modifying?
- Spring Data treats the method as a query and calls `getResultList()` on an UPDATE or DELETE.
  - Hibernate rejects that with an **`InvalidDataAccessApiUsageException`** that wraps an `IllegalStateException` or `IllegalSelectQueryException`, saying the statement is not a select.

- The fix is to add `@Modifying` and make sure the call runs inside a **`@Transactional`** method that isn't read-only.

---

### Q: Is clearAutomatically always safe?
- Not always.
  - **`clear()` detaches every entity** in the persistence context, not just the updated ones.
  - Entities the caller still holds become detached, so later changes to them are **not saved**, and touching their unloaded lazy associations throws `LazyInitializationException`.

- That's why I keep bulk updates in their own **service method or transaction**, and reload whatever I need afterwards, rather than mixing them into code that works with many managed entities.

---

### Q: When do you use a bulk @Modifying query instead of loading entities?
- I use it when the **same change applies to many rows** and no per-entity logic is needed, for example marking expired carts, cancelling stale orders or a price adjustment.
  - One statement replaces thousands of selects and updates.

- I load entities instead when domain rules, listeners, auditing or optimistic locking matter, or when only a few rows change.
  - Dirty checking with JDBC batching is efficient enough there.

## JPA 22 — Specifications / Criteria API / Querydsl

**Answer:**
- All three solve **dynamic queries**: search screens where any combination of filters may be set, so the WHERE clause is built at **runtime**.
  - Writing one `@Query` per combination, or concatenating JPQL strings, doesn't scale and is error-prone.

- The **Criteria API** is the JPA standard: you build the query as Java objects through `CriteriaBuilder`, which is type-safe but verbose.
  - **Spring Data Specifications** wrap Criteria predicates into small **reusable, combinable** pieces, such as `nameContains(..)` and `priceAtMost(..)`, and the repository runs them through **`JpaSpecificationExecutor`**.

- **Querydsl** is a separate library that generates `Q` classes from entities and gives a **fluent, readable** query DSL: `product.price.loe(max).and(product.name.containsIgnoreCase(n))`.
  - I default to **Specifications**, because they need no extra dependency or code generation, and use Querydsl when a team prefers its readability for many complex queries.

**Key points:**
- **A specification is one predicate**:
  - Each method returns a predicate for one filter, or **`unrestricted()`** when the filter isn't set, so it adds nothing to the WHERE clause.
  - Spring Data JPA 4 added **`PredicateSpecification`**, which needs only the root and the builder, and stopped accepting `null` specs.
```java
public static PredicateSpecification<Product> priceAtMost(BigDecimal max) {
    if (max == null) return PredicateSpecification.unrestricted();
    return (from, cb) -> cb.lessThanOrEqualTo(from.<BigDecimal>get("price"), max);
}
```

- **Composing**:
  - Combine specs with `and`, `or`, `not`, `allOf` and `anyOf`.
  - Only the filters that are set end up in the SQL.
```java
public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {}

var spec = PredicateSpecification.allOf(nameContains(name), priceAtLeast(min), priceAtMost(max));
productRepository.findAll(Specification.where(spec), Sort.by("name"));
// name + max set ->  where lower(p.name) like ? and p.price <= ?
```

- **`JpaSpecificationExecutor` methods**:
  - `findAll(spec)`, `findAll(spec, pageable)`, `findAll(spec, sort)`, `count`, `exists` and `findOne`.
  - Since Spring Data JPA 4 there are also `update` and `delete` specs.
  - `findBy(spec, q -> q.as(Dto.class).page(pageable))` adds **projections and paging** through a fluent query.

- **Plain Criteria API**:
  - It's useful when you need full control, such as subqueries, multiselect or tuple results, outside Spring Data.
  - The same filter takes much more code.
```java
CriteriaBuilder cb = em.getCriteriaBuilder();
CriteriaQuery<Product> q = cb.createQuery(Product.class);
Root<Product> p = q.from(Product.class);
q.select(p).where(cb.lessThanOrEqualTo(p.<BigDecimal>get("price"), max));
List<Product> result = em.createQuery(q).getResultList();
```

- **Type safety with the metamodel**:
  - String attribute names like `"price"` only fail at **runtime**.
  - The **Hibernate processor** (`hibernate-processor`, an annotation processor) generates `Product_` classes, so `from.get(Product_.price)` is checked at **compile time**.
  - Querydsl's `QProduct` gives the same safety.

**Follow-ups:**

### Q: Specifications vs Querydsl — which would you pick?
- **Specifications** are built into Spring Data JPA, so there's no extra dependency or build plugin, and they compose well for search filters.
  - Their downside is the verbose Criteria syntax inside each spec.

- **Querydsl** reads almost like SQL and is great for complex joins and projections, but it needs **code generation**.
  - The original project went largely unmaintained, so teams now use the community **OpenFeign fork**.
  - I pick Specifications for typical filter screens and Querydsl only if the team already uses it.

---

### Q: How do you handle optional filters without Specifications?
- One trick is a JPQL query with **null checks**: `where (:name is null or p.name like :name) and (:max is null or p.price <= :max)`.
  - It works for a few filters, but the database gets one generic query that's harder to optimise, and some drivers struggle with typing null parameters.

- **Query by Example** (`Example.of(probe)`) is another option for simple equality and like matching, but it can't do ranges such as `price <= max`.
  - For real search screens, Specifications are cleaner.

---

### Q: Can Specifications fetch associations or avoid N+1?
- Yes.
  - Inside a spec you can call `root.fetch("items", JoinType.LEFT)`, but it has to be skipped for the **count query** that paging runs.
  - The usual check is `query.getResultType() != Long.class`.

- A cleaner way is to combine `findAll(spec, pageable)` with **`@EntityGraph`** on an overridden repository method, or with `default_batch_fetch_size`.
  - That keeps the specs about filtering only.

## JPA 23 — Pagination & sorting — Pageable in the API (page/size/sort params), Page vs Slice vs keyset (scroll)

**Answer:**
- In a Spring MVC controller, a **`Pageable`** parameter is filled automatically from the **`page`, `size` and `sort`** query params, for example `?page=0&size=20&sort=placedAt,desc`, and passed straight to the repository.
  - Pages are **0-based**, `@PageableDefault` sets the defaults, and `max-page-size` stops clients from asking for a million rows.

- A **`Page`** returns the content plus **total elements and total pages**, which costs an extra **count query**.
  - A **`Slice`** only knows whether there's a **next** page: it fetches `size + 1` rows and runs no count, which suits "load more" lists.

- Both use **offset pagination**, which gets **slower on deep pages** and can skip or repeat rows when data changes between requests.
  - **Keyset (cursor) pagination**, done with Spring Data's **scroll API** (`Window`, `ScrollPosition`), continues from the **last seen sort values** with a WHERE clause.
  - It's fast on any page and stable, but you can't jump to page N.

**Key points:**
- **Pageable in the controller**:
  - Return `PagedModel` (or a DTO) rather than raw `PageImpl`, because Spring Data warns that `PageImpl`'s JSON structure isn't stable.
  - Configure a global maximum page size.
```java
@GetMapping
public PagedModel<OrderResponse> recent(
        @PageableDefault(size = 20, sort = "placedAt", direction = Sort.Direction.DESC) Pageable pageable) {
    return new PagedModel<>(orderService.findRecentOrders(pageable));
}
```
```yaml
spring.data.web.pageable.max-page-size: 100
```

- **Sorting comes from the client**:
  - Spring Data rejects unknown properties with **`PropertyReferenceException`**, but a client can still sort by any real field, including unindexed ones that are slow on large tables.
  - In public APIs I **whitelist** the allowed sort fields, and I make sure the common sorts have an **index**.

- **Page vs Slice**:
  - Just change the return type.
  - **`Slice`** skips the count, which matters when `count(*)` over a big filtered table is expensive.
  - For a complex `@Query`, give `Page` an explicit **`countQuery`**.
```java
Page<Order>  findByStatus(OrderStatus status, Pageable pageable);   // select ... limit/offset + select count(*)
Slice<Order> findByCustomerEmail(String email, Pageable pageable);  // select ... limit size+1, no count
```

- **Why deep offsets are slow**:
  - `offset 100000 limit 20` makes the database **read and throw away** 100,000 rows.
  - Rows inserted or deleted between requests also shift the offsets, so users see duplicates or miss items.

- **Keyset scrolling with `Window`**:
  - The sort must be **unique and deterministic**, so add the id as a tie-breaker.
  - The client sends back the last row's keys, which Spring Data turns into a WHERE condition.
  - An **index** on the filter plus sort columns makes every page equally fast.
```java
Window<Order> findByCustomerEmailOrderByPlacedAtDescIdDesc(String email, ScrollPosition position, Limit limit);

Window<Order> first = repo.findByCustomerEmailOrderByPlacedAtDescIdDesc(email, ScrollPosition.keyset(), Limit.of(20));
ScrollPosition next = first.positionAt(first.size() - 1);   // keys: {placedAt=..., id=...}
// next page SQL: where customer_email=? and (placed_at<? or (placed_at=? and id<?)) order by placed_at desc, id desc limit 21
```
```sql
create index idx_orders_customer_placed on orders (customer_email, placed_at desc, id desc);
```

**Follow-ups:**

### Q: When would you choose offset vs keyset pagination?
- I use **offset pagination** (`Page`) for admin tables and back-office screens: users want **page numbers and totals**, the data sets are moderate, and nobody goes to page 5,000.

- I use **keyset** for **infinite scroll, feeds, mobile apps, public APIs and exports** over big or fast-changing tables.
  - Performance stays constant and items don't shift between pages.
  - The trade-off is that there's no "jump to page N" and no total count.

---

### Q: Why must the sort include a unique column like id?
- If several rows share the same `placed_at`, their order isn't defined, so the database may return them in a **different order on each query**.
  - Offset pages can then repeat or skip rows, and a keyset can't tell where to continue among equal values.

- Adding **`id` as the last sort key** makes the order **total and stable**.
  - It's also required for keyset scrolling, because the cursor must point to exactly one row.

---

### Q: How do you expose a keyset cursor in a REST API?
- I return an **opaque `nextCursor`** token, usually the last row's sort keys **Base64-encoded**, plus `null` when there are no more rows.
  - The client just sends `?cursor=...` back.
  - Clients never build cursors themselves, so the format can change later.

- The server decodes and validates the token, returning **400 for a malformed cursor**, and turns it into `ScrollPosition.forward(keys)` for the repository.

---

### Q: What about pagination with JOIN FETCH?
- Paging a query that **join-fetches a collection** multiplies rows, so a page limit would cut through an order's items.
  - Older Hibernate versions paged **in memory** with the HHH90003004 warning, while Hibernate 7 pages the parents in a **subquery** (JPA 15).

- The safe pattern is still to page the **parents only** and load the children with `default_batch_fetch_size`, or with a second query by the page's ids.

## JPA 24 — Custom repository implementations

**Answer:**
- When a query can't be expressed as a derived query, `@Query` or a Specification, I add a **repository fragment**.
  - That's a separate interface with my own implementation class, which the main repository extends.
  - Spring Data **merges** the generated methods and my hand-written ones into one repository proxy.

- The implementation class must be named after the fragment interface with an **`Impl` suffix**, such as `OrderRepositoryCustomImpl`.
  - It's a normal Spring bean, so it can inject the **`EntityManager`**, `JdbcClient` or anything else.

- Typical uses are **complex dynamic queries** with the Criteria API, Hibernate-specific features, native SQL with manual mapping, or bulk JDBC operations, while callers still use one repository.

**Key points:**
- **The fragment pattern**:
  - Three pieces.
  - A fragment interface, its `Impl` class, and the repository extending both `JpaRepository` and the fragment.
```java
public interface OrderRepositoryCustom {
    List<OrderSummary> search(OrderSearchFilter filter);
}

class OrderRepositoryCustomImpl implements OrderRepositoryCustom {
    private final EntityManager em;
    OrderRepositoryCustomImpl(EntityManager em) { this.em = em; }

    public List<OrderSummary> search(OrderSearchFilter filter) {
        // Criteria API / dynamic JPQL / native SQL built here
    }
}

public interface OrderRepository extends JpaRepository<Order, Long>, OrderRepositoryCustom { }
```

- **Naming is the contract**:
  - Spring finds the implementation by the **`Impl` postfix**.
  - A typo in the class name means Spring tries to **derive a query** from the method name and fails at startup with "No property search found".
  - The postfix can be changed with `@EnableJpaRepositories(repositoryImplementationPostfix = ...)`.

- **Overriding built-in methods**:
  - A fragment can declare a method with the same signature as a `CrudRepository` method, such as `save`, and its implementation **wins** over `SimpleJpaRepository`.
  - I rarely use this, because it surprises readers.

- **Custom base repository**:
  - To add a method to **every** repository, extend `SimpleJpaRepository` and register it with `@EnableJpaRepositories(repositoryBaseClass = MyBaseRepository.class)`.
  - A common example is a `refresh(entity)` or `findByIdOrThrow(id)` method.

**Follow-ups:**

### Q: Fragment vs just writing a separate @Repository class?
- Both work.
  - A **fragment** keeps one entry point (`orderRepository.search(...)`), so services don't need to know which queries are generated and which are hand-written, and tests can mock one interface.

- A **separate query class**, like ShopLite's `ProductStatsQuery` using `JdbcClient`, is clearer when the code is a different concern, such as reporting SQL over several tables.
  - Many teams prefer this for read models.

---

### Q: Are custom implementations transactional?
- Not automatically.
  - `SimpleJpaRepository` has `@Transactional` on its methods, but your `Impl` class doesn't, so it joins the **caller's transaction** if one exists.
  - If it writes data, annotate the method with `@Transactional`, or call it from a transactional service method.

## JPA 25 — Auditing (@CreatedDate, @LastModifiedBy, @EnableJpaAuditing)

**Answer:**
- **Spring Data auditing** fills in **who and when** automatically: `@CreatedDate`, `@LastModifiedDate`, `@CreatedBy` and `@LastModifiedBy` fields are set when an entity is inserted or updated.
  - You turn it on with **`@EnableJpaAuditing`** and attach **`AuditingEntityListener`** to the entity.

- The timestamps come from a **`DateTimeProvider`**, which defaults to the current time.
  - The user comes from an **`AuditorAware<T>`** bean that you write, usually reading the current user from **Spring Security's `SecurityContext`**, with a fallback like `"system"` for jobs.

- The usual place for these fields is a shared **`@MappedSuperclass`**, so every entity gets them.
  - Auditing runs through **JPA lifecycle callbacks** (`@PrePersist`/`@PreUpdate`), so it only works for changes that go **through the persistence context**.
  - Bulk JPQL or native updates bypass it.

**Key points:**
- **Shared base class**:
  - The listener on the mapped superclass applies to every entity that extends it.
  - Use `updatable = false` on the created columns so they can never be overwritten.
```java
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class AuditableEntity {
    @CreatedDate      @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @CreatedBy        @Column(name = "created_by", nullable = false, updatable = false) private String createdBy;
    @LastModifiedDate @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @LastModifiedBy   @Column(name = "updated_by", nullable = false) private String updatedBy;
}
```

- **Enabling it and supplying the user and time**:
  - `AuditorAware` returns the current principal's name.
  - A `DateTimeProvider` built on an injected **`Clock`** makes timestamps testable.
```java
@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorAware", dateTimeProviderRef = "auditingDateTimeProvider")
class JpaAuditingConfig {
    @Bean AuditorAware<String> auditorAware() {
        return () -> Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .filter(a -> a.isAuthenticated() && !(a instanceof AnonymousAuthenticationToken))
                .map(Authentication::getName)
                .or(() -> Optional.of("system"));
    }
    @Bean DateTimeProvider auditingDateTimeProvider(Clock clock) {
        return () -> Optional.of(Instant.now(clock));
    }
}
```

- **On insert, both pairs are set**:
  - By default the "modified" fields are filled at creation too (`modifyOnCreate = true`), so `updated_at` equals `created_at` for a new row.
  - On later updates, only the modified fields change, and only when the entity is actually **dirty**.

- **What auditing does NOT catch**:
  - `@Modifying` bulk updates, native SQL and changes from other systems.
  - Set `updated_at` yourself in the bulk query, or use a **database trigger** when every write path must be covered.
```java
@Query("update Product p set p.price = :price, p.updatedAt = :now, p.updatedBy = :user where ...")
```

- **Full history vs last change**:
  - These four fields record only the **latest** change.
  - For a complete change history, use **Hibernate Envers** (`@Audited`), which writes every revision to `_AUD` tables, or database-level change-data capture.

**Follow-ups:**

### Q: How is the auditing config wired together if nothing calls it?
- Everything is linked through **annotations and bean names**.
  - `@EnableJpaAuditing` registers Spring Data's **`AuditingHandler`**, and `auditorAwareRef` and `dateTimeProviderRef` point to the `AuditorAware` and `DateTimeProvider` beans **by name**.
  - Rename a bean method without updating the string, and startup fails.

- The entity opts in with **`@EntityListeners(AuditingEntityListener.class)`**.
  - Hibernate calls that listener on `@PrePersist` and `@PreUpdate`, and Spring Data has injected the `AuditingHandler` into it.
  - The handler asks the two beans for the time and the user, then finds the `@CreatedDate` and `@LastModifiedBy` fields **by reflection** and sets them, so no setters are needed.
```
save / dirty checking → @PrePersist/@PreUpdate → AuditingEntityListener → AuditingHandler
    → DateTimeProvider.getNow()          → createdAt / updatedAt
    → AuditorAware.getCurrentAuditor()   → createdBy / updatedBy
```

- Missing **`@EnableJpaAuditing` or the listener** leaves all fields null, so NOT NULL inserts fail.
  - A missing `AuditorAware` leaves only the "by" fields null.
  - Without a `DateTimeProvider`, Spring Data falls back to the current system time.

---

### Q: Spring Data auditing vs Hibernate @CreationTimestamp / @UpdateTimestamp?
- Hibernate's **`@CreationTimestamp` and `@UpdateTimestamp`** only fill **timestamps**, need no configuration and work without Spring Data.
  - They don't record **who** made the change.

- **Spring Data auditing** covers both **who and when**, takes the time from a pluggable `DateTimeProvider` (easy to fix in tests) and gets the user from `AuditorAware`.
  - I use it when user tracking matters, which is usually the case in business apps.

---

### Q: Where does AuditorAware get the user in a background job or Kafka listener?
- There's **no HTTP request and no security context** there, so `getAuthentication()` is null.
  - A good `AuditorAware` falls back to a **technical user** such as `"system"` or the job name.
  - Otherwise the NOT NULL `created_by` column fails the insert.

- For messages, some teams put the original user into the **message headers** and set a security context for the duration of the handler, so the audit fields show the real initiator.

---

### Q: Why use Instant for audit timestamps?
- **`Instant`** is a point on the UTC timeline, and it maps cleanly to PostgreSQL **`timestamptz`**.
  - It avoids the time zone mistakes that `LocalDateTime` invites when servers or users are in different zones.

- The API layer can convert it to the user's local time for display.
  - In the database, every audit timestamp stays comparable.

---

### Q: How do you get a complete change history, not just the last change?
- **Hibernate Envers** adds `@Audited` to entities and records every insert, update and delete in revision tables, with a revision entity that can hold the user and timestamp.
  - You can query an entity **as of a given revision**.

- The alternatives are **database triggers** writing to history tables, or **CDC** tools like Debezium streaming the write-ahead log.
  - Those also capture changes made outside the app.

## JPA 26 — How @Transactional works (proxies, self-invocation, checked vs unchecked rollback)

**Answer:**
- `@Transactional` works through a **Spring AOP proxy** around the bean.
  - When a call comes in, the proxy **starts a transaction** (through the transaction manager, `JpaTransactionManager` in a JPA app), calls your method, and then **commits** if it returned normally or **rolls back** if it threw.

- The transaction is tied to the **current thread**.
  - So every repository the method calls on that thread **joins the same transaction** automatically.

- Because it's proxy-based, only **calls that come through the proxy** are transactional.
  - **Self-invocation**, meaning `this.otherMethod()` inside the same class, goes straight to the target object and **ignores** the annotation.
  - The same applies to `private` methods and to objects not managed by Spring.
```java
@Service
public class OrderService {

    public void placeAll(List<PlaceOrderRequest> requests) {
        requests.forEach(r -> this.placeOrder(r));   // ❌ self-invocation: proxy skipped, no tx
    }

    @Transactional
    public OrderResponse placeOrder(PlaceOrderRequest r) { ... }   // ✅ tx only when called via the proxy

    @Transactional
    private void markPaid(Order o) { ... }          // ❌ private: never intercepted
}

@RestController
class OrderController {
    private final OrderService orderService;          // injected → this is the proxy

    void place(PlaceOrderRequest r) {
        orderService.placeOrder(r);                    // ✅ goes through the proxy → tx starts
        new OrderService(...).placeOrder(r);           // ❌ created with new: not a Spring bean, no proxy
    }
}
```

- By default, Spring rolls back only on **unchecked exceptions** (`RuntimeException` and `Error`).
  - A **checked exception commits** the transaction, unless you add `rollbackFor = SomeCheckedException.class` or make the exception unchecked.

**Key points:**
- **The proxy flow**: the caller holds a reference to the proxy, not to your object, and the transaction logic runs around the real method.
```
controller → [OrderService proxy] → TransactionInterceptor
                 begin tx (JpaTransactionManager: new EntityManager + JDBC connection, autocommit off)
                 → real OrderService.placeOrder()  → repositories join the same tx
                 ← return  → flush + commit       |  ← RuntimeException → rollback
```

- **Self-invocation bypasses the proxy**:
  - Here, `placeAll` has no transaction, and the inner `@Transactional` is ignored.
  - The fixes are to move the method to **another bean**, use **`TransactionTemplate`** for programmatic transactions, or annotate the outer public method.
```java
public void placeAll(List<PlaceOrderRequest> requests) {
    requests.forEach(this::placeOrder);       // this.placeOrder → no proxy → no transaction
}
@Transactional
public OrderResponse placeOrder(PlaceOrderRequest r) { ... }
```

- **Method visibility**:
  - `private` methods are never intercepted.
  - Since **Spring 6**, class-based (CGLIB) proxies also handle **`protected` and package-private** methods.
  - `final` methods and `final` classes can't be proxied with CGLIB.

- **Rollback rules**:
  - Checked exceptions commit by default, which is a convention inherited from EJB, where a checked exception is a **business outcome** the caller can handle.
  - Use `rollbackFor` for checked exceptions that must undo the work, and `noRollbackFor` for runtime exceptions that shouldn't.
```java
@Transactional(rollbackFor = PaymentDeclinedException.class)
public OrderResponse placeOrder(PlaceOrderRequest request) throws PaymentDeclinedException {
    orderRepository.saveAndFlush(order);          // INSERT sent
    paymentGateway.charge(...);                   // throws checked → rolled back thanks to rollbackFor
}
```

- **Swallowing exceptions changes the outcome**:
  - If you **catch** the exception inside the transactional method, the proxy never sees it and **commits**.
  - If an inner `@Transactional` method (REQUIRED) threw a runtime exception, the shared transaction is already **marked rollback-only**, so the outer commit fails with **`UnexpectedRollbackException`**.

- **Where to put it**:
  - On **service methods** that form one business operation, not on controllers or repositories.
  - A class-level `@Transactional(readOnly = true)` with method-level `@Transactional` on writes is a common default.
  - Spring also supports `jakarta.transaction.Transactional`, but its rollback attribute is called `rollbackOn`, and Spring's annotation offers more, such as `readOnly` and `propagation` names.

**Follow-ups:**

### Q: Why does @Transactional not work when I call the method from the same class?
- The annotation is applied by the **proxy around the bean**.
  - Inside the class, `this` refers to the **raw object**, not the proxy, so the call never passes through the `TransactionInterceptor`.
  - No transaction starts, and settings like `REQUIRES_NEW` are silently ignored.

- The usual fix is to **extract the method into a separate bean**, for example a `PaymentService`, and inject it.
  - Other options are `TransactionTemplate`, or injecting the bean into itself with `@Lazy`, which works but is considered a smell.

---

### Q: How do you check whether a transaction is really active?
- Turn on **`org.springframework.orm.jpa.JpaTransactionManager: DEBUG`**.
  - It logs `Creating new transaction with name [com.shoplite.order.OrderService.placeOrder]: PROPAGATION_REQUIRED,ISOLATION_DEFAULT`, `Participating in existing transaction`, `Committing` and `Rolling back`, which makes missing or unexpected transactions obvious.

- In code or tests, **`TransactionSynchronizationManager.isActualTransactionActive()`** returns whether the current thread has a transaction.

---

### Q: What is UnexpectedRollbackException?
- It happens when an **inner `@Transactional` method** that shares the outer transaction (REQUIRED) throws a runtime exception.
  - The interceptor **marks the whole transaction rollback-only**.
  - If the outer method **catches** that exception and returns normally, its commit attempt finds the rollback-only flag and throws `UnexpectedRollbackException`.

- The fix is to not swallow the exception.
  - If the inner work really should be independent, run it with **`REQUIRES_NEW`** in a separate bean, so its failure doesn't poison the outer transaction (JPA 27).

---

### Q: Does @Transactional work on interfaces and on private methods?
- Spring recommends annotating **concrete classes or their methods**.
  - Annotations on interfaces work with interface-based JDK proxies and are also detected by CGLIB proxies in recent Spring versions, but class-level annotation is clearer.

- **Private** methods are never transactional, because a proxy can't override them.
  - Since Spring 6, CGLIB proxies support protected and package-private methods too.

## JPA 27 — Propagation — REQUIRED vs REQUIRES_NEW

**Answer:**
- **Propagation** decides what a `@Transactional` method does when it's called while **another transaction is already running** on the thread.
  - It's the answer to "join the caller's transaction, start my own, or run without one?"

- **`REQUIRED`** is the default.
  - It **joins** the existing transaction if there is one, or starts a new one if not, so everything **commits or rolls back together** as one unit.

- **`REQUIRES_NEW`** **suspends** the caller's transaction and starts a **completely independent** one, with its own `EntityManager` and **its own JDBC connection**.
  - It commits or rolls back on its own, so its work **survives** an outer rollback.
  - The classic use is an **audit or attempt log** that must be kept even when the business operation fails.

**Key points:**
- **REQUIRED joins**:
  - Repository calls and other services called from a transactional method just **participate** in the same transaction.
  - If any part throws a runtime exception, the **whole unit** rolls back.
```java
@Transactional                                   // REQUIRED: starts the tx
public OrderResponse placeOrder(...) {
    orderRepository.saveAndFlush(order);         // REQUIRED: joins ("Participating in existing transaction")
}
```

- **REQUIRES_NEW is independent**:
  - The outer transaction is **paused** while the inner one runs and **commits**.
  - Then the outer one resumes.
  - If the outer transaction later rolls back, the inner commit **stays**.
```java
@Service
public class PaymentAttemptService {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDeclined(String reference, BigDecimal amount, String reason) {
        repository.save(new PaymentAttempt(reference, amount, DECLINED, reason, Instant.now(clock)));
    }                                            // commits here, even if placeOrder rolls back afterwards
}
```

- **It must be a separate bean**:
  - `REQUIRES_NEW` only works when the call goes **through the proxy**.
  - Calling a `REQUIRES_NEW` method on `this` silently **joins** the outer transaction instead (self-invocation, JPA 26).

- **Costs and traps**:
  - Each `REQUIRES_NEW` needs a **second database connection** while the first is still held. Under load, every thread can end up holding one connection and waiting for another, and the **pool runs dry**.
  - The inner transaction **can't see** rows the outer one hasn't committed yet. If the inner insert has a foreign key to such a row, it **waits for the outer transaction**, which is waiting for it, so they block each other forever. Store a plain reference value instead of a foreign key.

- **The other propagation types**, in brief:
  - **`SUPPORTS`** joins a transaction if one exists and otherwise runs without one.
  - **`MANDATORY`** throws if no transaction exists.
  - **`NOT_SUPPORTED`** suspends the current transaction and runs without one.
  - **`NEVER`** throws if a transaction exists.
  - **`NESTED`** uses a **savepoint** inside the same transaction. It works with JDBC/`JdbcTemplate`, but not reliably with JPA entity changes.

**Follow-ups:**

### Q: If the outer transaction rolls back, is the REQUIRES_NEW work rolled back too?
- **No.**
  - The inner transaction already **committed** and is finished, so nothing the outer transaction does can undo it.
  - That's exactly why it's used for audit logs, failed-attempt records and similar data you must keep.

- The reverse is different: if the inner method **throws** and the outer one doesn't catch it, the exception propagates and the **outer** transaction rolls back as well.

---

### Q: What happens if an inner REQUIRED method throws and the outer method catches the exception?
- Because both share **one physical transaction**, the inner failure marks it **rollback-only**.
  - The outer method continues and tries to commit, and Spring throws **`UnexpectedRollbackException`**, so the "caught" failure still rolls everything back.

- If the inner work is truly optional, run it in **`REQUIRES_NEW`** in another bean, so its failure is isolated and the outer transaction can still commit.

---

### Q: What's the difference between REQUIRES_NEW and NESTED?
- **`REQUIRES_NEW`** is a **separate physical transaction** on another connection, which commits independently and survives an outer rollback.

- **`NESTED`** is **one physical transaction with a savepoint**.
  - An inner failure rolls back only to the savepoint, but an **outer rollback undoes everything**, including the nested part.
  - With `JpaTransactionManager`, savepoints apply to JDBC operations, so `REQUIRES_NEW` is the common choice in JPA apps.

## JPA 28 — Isolation levels and anomalies

**Answer:**
- The **isolation level** decides how much one transaction can **see of other transactions' changes** while they run concurrently.
  - Higher isolation prevents more **anomalies**, but costs more locking, retries or throughput.

- The SQL standard defines four levels: **READ UNCOMMITTED**, **READ COMMITTED**, **REPEATABLE READ** and **SERIALIZABLE**.
  - Each one prevents more of three classic anomalies: **dirty reads**, **non-repeatable reads** and **phantom reads**.

- In Spring, you set it per method with **`@Transactional(isolation = Isolation.REPEATABLE_READ)`**.
  - The default, `Isolation.DEFAULT`, means "use the **database's default**", which is **READ COMMITTED** in PostgreSQL, Oracle and SQL Server, and REPEATABLE READ in MySQL InnoDB.
  - Most applications keep the default and handle conflicts with **optimistic locking** (JPA 30).

**Key points:**
- **The three anomalies:**
  - **Dirty read**: you read data another transaction **hasn't committed yet**, and it may roll back.
  - **Non-repeatable read**: you read the **same row twice** and get different values, because someone committed an update in between.
  - **Phantom read**: you run the **same query twice** and get **new or missing rows**, because someone inserted or deleted matching rows.

- **Which level prevents what (SQL standard):**
```
                     dirty read   non-repeatable read   phantom read
READ UNCOMMITTED        yes              yes                yes
READ COMMITTED          no               yes                yes
REPEATABLE READ         no               no                 yes
SERIALIZABLE            no               no                 no
```

- **Setting it in Spring**:
  - The isolation level is applied when the **transaction starts**, so it only matters on the method that **begins** the transaction.
  - A `REQUIRED` method that joins an existing transaction can't change its isolation.
```java
@Transactional(isolation = Isolation.REPEATABLE_READ)
public SalesReport monthlyReport(YearMonth month) {
    // several queries that must all see the same consistent snapshot
}
```

- **PostgreSQL specifics**:
  - PostgreSQL keeps old versions of rows, so readers see a **snapshot** instead of waiting for locks (this is called **MVCC**).
  - Because of that:
  - **READ UNCOMMITTED behaves like READ COMMITTED**, so dirty reads never happen.
  - Its **REPEATABLE READ** sees one snapshot for the whole transaction, so it also prevents phantoms.
  - If you update a row that someone else changed after your snapshot, PostgreSQL stops your transaction with **"could not serialize access due to concurrent update"** instead of waiting.

- **Higher isolation means retries**:
  - Under REPEATABLE READ or SERIALIZABLE, conflicts end in a **serialization failure** (SQLSTATE `40001`).
  - Spring surfaces it as a **`ConcurrencyFailureException`** subtype, typically `CannotAcquireLockException`.
  - The application must **retry the whole transaction**, for example with Spring's `@Retryable`.

- **Lost update** is the anomaly that matters most in practice.
  - Two users read the same stock, both subtract, and the second write silently **overwrites** the first.
  - READ COMMITTED doesn't prevent it.
  - The usual fixes are **`@Version` optimistic locking**, a **`SELECT ... FOR UPDATE`** pessimistic lock, or an atomic `UPDATE ... SET stock = stock - :qty`.

**Follow-ups:**

### Q: Which isolation level do you use in production, and why?
- Usually the **database default, READ COMMITTED**, because it's fast, never blocks readers, and avoids dirty reads.
  - Real conflicts like two people buying the last item are handled **explicitly** with optimistic locking (`@Version`) or a targeted pessimistic lock, not by raising the isolation for everything.

- REPEATABLE READ is used for **reports or calculations** that run several queries and need **one consistent snapshot**.
  - SERIALIZABLE is reserved for rare invariants that span many rows, and it always comes with a **retry** strategy.

---

### Q: Why doesn't my isolation setting take effect?
- Isolation applies only when a **new transaction begins**.
  - If the method **joins** an outer transaction (REQUIRED), the outer transaction's level wins, and the inner setting is ignored.
  - Spring can reject the mismatch if `validateExistingTransaction` is enabled on the transaction manager.

- The usual proxy rules also apply: a **self-invoked** or private method gets no transaction at all, so no isolation is set.

---

### Q: What's the difference between isolation and locking?
- **Isolation** is the database-wide rule for what concurrent transactions can **see**, set once per transaction.
  - **Locking** is an **explicit, targeted** choice on specific rows, such as `@Version` checks or `SELECT ... FOR UPDATE` via `@Lock(PESSIMISTIC_WRITE)`.

- In practice, you keep the default isolation and **add locking only where a real conflict exists**, which is cheaper than making every transaction stricter.

## JPA 29 — What readOnly = true really does

**Answer:**
- `@Transactional(readOnly = true)` is a **hint and optimization** for transactions that only read.
  - With JPA and Hibernate, Spring uses it to **skip flushing and dirty checking**, so Hibernate doesn't keep **snapshot copies** of loaded entities.
  - That saves memory and CPU on large reads.

- Spring also calls **`Connection.setReadOnly(true)`** on the JDBC connection.
  - The PostgreSQL driver turns that into a **read-only database transaction**, so a write statement fails with **"cannot execute UPDATE in a read-only transaction"**.

- It's **not a security feature**.
  - If the method **joins an existing read-write transaction**, the flag is ignored.
  - The common pattern is **class-level `@Transactional(readOnly = true)`** on a service, with plain `@Transactional` on the write methods, which is exactly what Spring Data's `SimpleJpaRepository` does.

**Key points:**
- **What Spring does with Hibernate** when a read-only transaction starts:
  - It sets the session's **flush mode to `MANUAL`**, so changes to entities are **never flushed** automatically at commit.
  - It marks the session **default read-only**, so loaded entities get **no snapshot**, and dirty checking is skipped entirely.
  - It sets the JDBC connection **read-only**, which the database and driver can use for optimizations or enforcement.

- **Changes to entities are silently dropped**: modifying a managed entity inside a read-only transaction produces **no UPDATE and no error**, which can surprise people.
```java
@Transactional(readOnly = true)
public void renameByMistake(Long id) {
    productRepository.findById(id).orElseThrow().setName("New name");   // no UPDATE: never flushed
}
```

- **The service pattern**:
  - Read-only by default at class level, overridden for write methods.
  - Method-level annotations **win** over class-level ones.
```java
@Service
@Transactional(readOnly = true)
public class OrderService {
    public Optional<OrderResponse> findOrder(Long id) { ... }     // read-only tx
    @Transactional
    public OrderResponse placeOrder(PlaceOrderRequest r) { ... }  // read-write tx
}
```

- **Only the outer transaction counts**:
  - A read-only method called from inside a read-write transaction (REQUIRED) **joins** it, and its `readOnly` flag is ignored.
  - The reverse, a write method called from a read-only transaction, joins the read-only one.
  - Its flushes are then skipped, or the database rejects them.

- **Read replicas**:
  - A **replica** is a read-only copy of the database.
  - Because the read-only flag is known when the transaction starts, apps often use it to send **read-only transactions to the replica** and everything else to the main database.
  - Spring has a routing `DataSource` for this, and a `LazyConnectionDataSourceProxy` makes sure the connection is picked only after Spring knows the transaction is read-only.

**Follow-ups:**

### Q: Is readOnly = true faster? Should every query method use it?
- Yes for JPA reads, because Hibernate skips **snapshots, dirty checking and the flush** at commit.
  - The gain is biggest when a transaction loads **many entities**.
  - For small lookups the difference is minor, but it costs nothing and documents intent.

- That's why `SimpleJpaRepository` marks its read methods read-only, and why a class-level `@Transactional(readOnly = true)` on services is a widely used default.

---

### Q: Does readOnly = true prevent writes?
- **Not reliably.**
  - Entity changes are simply **not flushed**, so no error is raised.
  - A native or `@Modifying` query is sent to the database, and only PostgreSQL's read-only transaction mode rejects it, with "cannot execute UPDATE in a read-only transaction".

- If the method joins an outer **read-write** transaction, the flag has **no effect at all**.
  - Writes should be prevented by **design and permissions**, not by this flag.

---

### Q: Do you need a transaction at all for read-only methods?
- Without one, each repository call opens its **own short transaction**, and lazy associations fail with **`LazyInitializationException`** once the call returns, because `open-in-view` is off.

- A read-only transaction around the whole service method gives **one consistent `EntityManager`** for all queries and lazy loading, with the read-only optimizations on top.

## JPA 30 — Optimistic (@Version) vs pessimistic locking

**Answer:**
- Both prevent the **lost update** problem.
  - Two transactions read the same row, both change it, and the second write silently **overwrites** the first.
  - They differ in **when** the conflict is handled: optimistic locking **detects** it at write time, while pessimistic locking **prevents** it by locking the row when it's read.

- **Optimistic locking** uses a **`@Version`** column.
  - Every UPDATE runs as `... where id = ? and version = ?` and increments the version.
  - If another transaction changed the row first, **0 rows** match, and Spring throws **`ObjectOptimisticLockingFailureException`**.
  - No database locks are held, so it scales well when conflicts are **rare**.

- **Pessimistic locking** uses **`@Lock(LockModeType.PESSIMISTIC_WRITE)`**, which issues **`SELECT ... FOR UPDATE`**.
  - Other transactions that want the same row **wait** until the lock holder commits.
  - It suits **hot rows with frequent conflicts**, like stock counters, where retrying would fail too often.

**Key points:**
- **`@Version` is all you need for optimistic locking**: Hibernate adds the version check to every UPDATE and DELETE automatically, and bumps the value.
```java
@Version
private Long version;
// update products set name=?, price=?, version=? where id=? and version=?
```

- **Across HTTP requests, compare the version yourself**:
  - The entity is **reloaded** in each request, so the client must send the version it saw, and the service rejects a stale one.
  - You can't just set the version field, because JPA ignores manual changes to it.
  - REST APIs often carry it as an **ETag / `If-Match`** header.
```java
if (!product.getVersion().equals(request.version())) {
    throw new ObjectOptimisticLockingFailureException(Product.class, id);   // → 409 Conflict
}
```

- **Pessimistic lock with Spring Data**:
  - Put `@Lock` on a repository method.
  - It must run **inside a transaction**, and the lock is held **until commit or rollback**.
```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
Optional<Product> findForUpdateById(Long id);
// select ... from products where id=? for no key update   (Hibernate's PostgreSQL form of FOR UPDATE)
```

- **Pessimistic risks**:
  - **Waiting threads** hold connections, so keep locked transactions **short**, with no remote calls inside.
  - **Deadlocks** happen when two transactions lock rows in **different orders**. Lock rows in a **consistent order**, for example sorted by id.
  - Set a **lock timeout** with the `jakarta.persistence.lock.timeout` query hint, or fail fast with **`NOWAIT` / `SKIP LOCKED`**.

- **Handling optimistic failures**:
  - Return **409 Conflict** so the client reloads and retries.
  - For **automatic** retries, retry the **whole transaction** from a fresh read, not just the save, for example with `@Retryable` around the service call.

- **Bulk JPQL updates skip the version**:
  - `update Product p set p.price = ...` doesn't touch `version` unless you write `update versioned Product ...` or set it yourself.
  - Concurrent editors won't notice the change.

**Follow-ups:**

### Q: When do you choose optimistic and when pessimistic?
- **Optimistic** is the default choice for most business data, like profiles, product details or orders being edited, where conflicts are **rare**.
  - It holds no locks, works across long user "think time" between GET and PUT, and costs only an occasional retry.

- **Pessimistic** is for **short, high-contention** operations on a few rows, like decrementing stock or a balance, where conflicts are **likely** and failing and retrying would waste work.
  - It can't span user think time, because locks only live as long as one transaction.

---

### Q: What exception do you get, and how do you handle it?
- Hibernate throws `StaleObjectStateException` or JPA's `OptimisticLockException`, and Spring translates it to **`ObjectOptimisticLockingFailureException`**, a subclass of `OptimisticLockingFailureException`.
  - It usually appears at **flush or commit**, not at the line that changed the entity.

- In a REST API, map it to **409 Conflict** with a message to reload.
  - For background jobs, **retry** the whole transactional method a few times.
  - For pessimistic lock timeouts, Spring throws a **`PessimisticLockingFailureException`** subtype, such as `CannotAcquireLockException`.

---

### Q: Can you use both on the same entity?
- Yes, and it's common: `@Version` protects all updates by default, and a **pessimistic lock** is added only on hot paths like stock reservation.
  - The locked transaction still **increments the version**, so a concurrent editor with an old version correctly gets a conflict.

- Without any lock, an **atomic UPDATE** like `update Product p set p.stockQuantity = p.stockQuantity - :qty where p.id = :id and p.stockQuantity >= :qty` is another safe option for simple counters.
  - It returns 0 when stock is insufficient.

## JPA 31 — ApplicationEvent, @EventListener, @TransactionalEventListener (run after commit)

**Answer:**
- Spring has a built-in **in-process event bus**.
  - A service publishes an event with **`ApplicationEventPublisher.publishEvent(...)`**, and any bean method annotated with **`@EventListener`** that accepts that event type is called.
  - This **decouples** the publisher from the side effects: `OrderService` doesn't need to know about email, metrics or search indexing.

- A plain `@EventListener` runs **immediately and synchronously**, on the same thread and **inside the publisher's transaction**.
  - So an email could be sent for an order that **rolls back** a moment later.

- **`@TransactionalEventListener`** delays the listener until a **transaction phase**, by default **`AFTER_COMMIT`**.
  - Side effects like emails, messages or cache updates then happen **only if the data was really saved**.
  - That's the standard fix for "notified about an order that doesn't exist".

**Key points:**
- **Events are plain objects**:
  - Since Spring 4.2, any object can be an event, and a **record** is the usual choice.
  - Extending `ApplicationEvent` is no longer needed.
```java
public record OrderPaidEvent(Long orderId, String customerEmail, BigDecimal total) {}

events.publishEvent(new OrderPaidEvent(saved.getId(), saved.getCustomerEmail(), saved.getTotal()));
```

- **The transaction phases** are `AFTER_COMMIT` (the default), `AFTER_ROLLBACK`, `AFTER_COMPLETION` (either outcome) and **`BEFORE_COMMIT`**.
  - `BEFORE_COMMIT` still runs inside the transaction, which is useful for last-moment writes that must commit together.
```java
@TransactionalEventListener                         // AFTER_COMMIT: only for committed orders
public void onOrderPaid(OrderPaidEvent event) {
    notificationService.send(event.customerEmail(), "Order " + event.orderId() + " paid");
}
```

- **No transaction means no call**:
  - If the event is published **outside a transaction**, a `@TransactionalEventListener` is **silently skipped**.
  - Set **`fallbackExecution = true`** if it should run anyway.

- **Writing to the database after commit**:
  - In `AFTER_COMMIT` the original transaction has already committed, so a plain repository save in the listener has **no transaction to commit it** and is silently lost.
  - Give the listener its **own** transaction with **`@Transactional(propagation = REQUIRES_NEW)`**, or make it `@Async` so it runs on another thread with a fresh transaction.

- **Make slow listeners async**:
  - Listeners run on the **request thread** by default, so a slow email would delay the HTTP response.
  - Add **`@Async`** together with **`@EnableAsync`**, and Spring Boot's auto-configured `applicationTaskExecutor` runs them on `task-N` threads.
  - Exceptions in async listeners **don't reach the caller**, so log or retry them.
```java
@Async
@TransactionalEventListener
public void onOrderPaid(OrderPaidEvent event) { ... }   // runs on task-1 after commit
```

- **In-memory events are lost on a crash**:
  - If the app dies right after commit, the after-commit listener never runs.
  - When delivery **must** happen, for example a message to another service, use the **transactional outbox pattern**: save the event row in the same transaction and publish it from a relay.
  - Spring Modulith's **event publication registry** does this.

**Follow-ups:**

### Q: What's the difference between @EventListener and @TransactionalEventListener?
- **`@EventListener`** runs **right away** during `publishEvent`, inside the caller's transaction.
  - If it throws, the exception propagates to the publisher and can **roll back** its transaction, which suits validations or work that must be atomic with the business change.

- **`@TransactionalEventListener`** is **queued** and runs at a transaction phase, usually **after commit**.
  - An exception there **can't roll back** the already committed data, so it suits side effects like notifications, cache eviction and outgoing messages.

---

### Q: Are Spring events synchronous or asynchronous?
- **Synchronous by default**:
  - `publishEvent` calls every listener **on the same thread** before returning.
  - A transactional listener runs on the same thread at commit time.

- They become asynchronous with **`@Async`** on the listener plus **`@EnableAsync`**, or by configuring the event multicaster with an executor.
  - Async listeners lose the caller's **thread-bound context**, such as the transaction, security context and MDC log fields, unless you propagate it.

---

### Q: Why not just call the notification service directly after save?
- Inside a `@Transactional` method, "after save" is still **before commit**.
  - The commit can still fail, for example on a constraint violation, an optimistic lock conflict or a flush error, and then the email has already gone out.

- Events also keep `OrderService` **focused**: new reactions like analytics, a loyalty update or a search index are added as **new listeners**, without changing the order code.
  - That's the open/closed principle at the module level.

## JPA 32 — HikariCP connection pooling

**Answer:**
- Opening a database connection is **expensive**: a TCP handshake, authentication and a server-side process per connection in PostgreSQL.
  - A **connection pool** opens a fixed set of connections once and **lends** them to threads.
  - A transaction borrows one at begin and **returns it** at commit or rollback.

- **HikariCP** is Spring Boot's **default pool**, auto-configured as soon as `spring-boot-starter-data-jpa` or `spring-boot-starter-jdbc` is on the classpath.
  - You tune it with **`spring.datasource.hikari.*`** properties, and Boot exposes its metrics, like `hikaricp.connections.active`, through Micrometer and Actuator.

- The key setting is **`maximum-pool-size`**, which defaults to **10**.
  - It caps how many transactions can run **at the same time**.
  - When every connection is busy, new requests **wait** up to `connection-timeout` (30 s by default) and then fail with **"Connection is not available, request timed out"**.

**Key points:**
- **The important settings:**
  - `maximum-pool-size`: the most connections allowed.
  - `minimum-idle`: Hikari recommends **leaving it equal** to the max, for a fixed-size pool.
  - `connection-timeout`: how long a thread waits for a free connection.
  - `max-lifetime`: retires connections **before** the database or a firewall kills them.
  - `keepalive-time`: pings idle connections so they stay alive.
  - `leak-detection-threshold`: logs a stack trace when a connection is held too long.
```yaml
spring:
  datasource:
    hikari:
      pool-name: shoplite-pool
      maximum-pool-size: 10
      minimum-idle: 10
      connection-timeout: 5000        # ms; fail fast instead of hanging 30 s
      max-lifetime: 1800000           # 30 min, below DB/proxy idle limits
      keepalive-time: 300000          # 5 min
      leak-detection-threshold: 20000 # warn if a connection is held > 20 s
```

- **Bigger is not better**:
  - A database can only really work on about as many queries at once as it has **CPU cores** (and disks).
  - Hikari's rule of thumb is roughly **`cores × 2`** plus a little, which is usually **10–20 connections**, even for busy apps.
  - With far more, the database spends its time **switching between queries** and waiting on locks, so everything gets slower.

- **Total connections across instances**:
  - Every app instance has its own pool, so **10 pods × 20 = 200** connections can exceed PostgreSQL's `max_connections`, which defaults to 100.
  - At scale, teams add **PgBouncer** or a cloud proxy, or reduce the per-pod pool.

- **What holds a connection too long** is the usual cause of pool exhaustion:
  - long transactions;
  - **remote HTTP calls inside `@Transactional`**;
  - `REQUIRES_NEW`, where one request needs **two** connections;
  - **lock waits**;
  - `open-in-view` keeping the connection for the whole request.
  
  Keep transactions **short**, and do I/O outside them.

- **Monitoring**:
  - Watch **`hikaricp.connections.active`**, **`hikaricp.connections.pending`** (threads waiting) and **`hikaricp.connections.acquire`** (time to get a connection).
  - Pending above zero for long periods means the pool is **too small** or connections are held **too long**.

**Follow-ups:**

### Q: How do you size the connection pool?
- Start small, around **10**, and measure under load.
  - Watch `pending` and `acquire` time in Hikari's metrics, and database CPU.
  - Increase only if threads wait while the database still has spare capacity.

- Remember that the pool limits **concurrent transactions**, not requests.
  - With **virtual threads**, thousands of requests can run at once, but they'll all queue for the same 10 connections.
  - The database stays the bottleneck, and the pool protects it.

---

### Q: What happens when the pool is exhausted?
- New callers **block** in `getConnection()` for up to `connection-timeout`, then get an `SQLTransientConnectionException`.
  - In Spring, this is wrapped in `CannotCreateTransactionException`, which becomes a 500 or 503 for the client.

- A classic self-inflicted case is `REQUIRES_NEW` under load.
  - Every request holds one connection and waits for a second, so with all connections taken, **nobody can proceed** until timeouts break the cycle.
  - That's a **pool deadlock**.

---

### Q: Why set max-lifetime, and what is a connection leak?
- Databases, load balancers and firewalls silently **drop idle or old connections**.
  - `max-lifetime`, set a bit **shorter** than those limits, makes Hikari replace connections gracefully, so the app never gets a dead one.

- A **leak** is a connection that's borrowed and **never returned**, for example manual JDBC code without try-with-resources.
  - `leak-detection-threshold` logs a **warning with the stack trace** of the code that borrowed it.
  - With Spring-managed transactions and repositories, leaks are rare.

---

### Q: How do you fix the REQUIRES_NEW pool deadlock?
- **Why it happens**:
  - The outer transaction **holds connection C1** for its whole duration, and the `REQUIRES_NEW` call inside it needs a **second connection C2 at the same moment**.
  - When every request is in that state, each one holds a connection while waiting for another, and nobody can finish.
  - The database can't detect this deadlock, because the wait is inside the **Java pool**.
  - Only Hikari's `connection-timeout` breaks it.
```
placeOrder ──── tx on C1 (held the whole time) ─────────────────►
                 lock row, insert order, charge card
                                 └─ REQUIRES_NEW → needs C2 while still holding C1 ✖
```

- **The rule behind every fix**: a request may use several connections **over time**, but must **never hold two at once**.

- **Fix 1: same transaction, commit a failed state.**
  - Write the attempt row with a plain repository call in the **same transaction**, on C1.
  - Because a rolled-back attempt would be lost, a decline must **not roll back**: save the declined attempt, mark the order **`PAYMENT_FAILED`**, release the stock, and **commit**.
  - The weakness is that the remote charge still runs while the connection and row lock are held.
```java
try {
    String receipt = paymentGateway.charge(...);
    attempts.save(PaymentAttempt.approved(...));    // same tx, same connection
    order.markPaid();
} catch (PaymentDeclinedException ex) {
    attempts.save(PaymentAttempt.declined(...));    // survives: nothing rolls back
    order.markPaymentFailed();
}
```

- **Fix 2: split into short transactions (preferred).**
  - In tx1, insert the order as `PENDING_PAYMENT` and reserve stock, then **commit**, which returns the connection and releases the lock.
  - Next, charge the card while holding **no connection**.
  - Finally, in tx2, save the attempt and mark the order PAID or PAYMENT_FAILED.
  - The orchestrating method has **no `@Transactional`**, and the two transactional methods live in a **separate bean**, so the calls go through its proxy.
```java
public OrderResponse placeOrder(PlaceOrderRequest request) throws PaymentDeclinedException {   // no @Transactional
    Order order = orderTx.createPending(request);                     // tx1 → commit → connection returned
    try {
        String receipt = paymentGateway.charge(order.reference(), order.total());   // no connection held
        return orderTx.markPaid(order.getId(), receipt);               // tx2
    } catch (PaymentDeclinedException ex) {
        orderTx.markPaymentFailed(order.getId(), ex.getMessage());     // tx2': release stock
        throw ex;
    }
}
```

- **Last resort: size the pool for it.**
  - Hikari's rule for avoiding pool deadlock is **`pool size ≥ threads × (connections per thread − 1) + 1`**.
  - For example, 10 concurrent requests that each need 2 connections means at least 11 connections, which guarantees one request can always finish.
  - It works, but it wastes connections, so removing the second connection is better.

## JPA 33 — Soft delete (Hibernate @SoftDelete)

**Answer:**
- **Soft delete** means a "deleted" row is **kept in the table** and only marked as deleted with a flag, instead of being removed with `DELETE`.
  - It's used when you need **history, audit, undo or legal retention**, for example for moderated reviews, customer accounts or documents.

- Since **Hibernate 6.4**, the **`@SoftDelete`** annotation does this declaratively.
  - `repository.delete(entity)` becomes `update ... set deleted = true`, and Hibernate **automatically adds `deleted = false`** to every load, query, join and collection for that entity.
  - Your code keeps calling normal delete and find methods.

- It replaces the older manual combination of **`@SQLDelete` + `@SQLRestriction`** (previously `@Where`).
  - The catch is that soft-deleted rows become **invisible everywhere**, including through associations from other entities.
  - So it fits data that should truly disappear from the application, not data that history still points to.

**Key points:**
- **The mapping**:
  - By default, Hibernate uses a `deleted` boolean column.
  - You can also choose `strategy = SoftDeleteType.ACTIVE`, an `active` column with inverted meaning, or **`SoftDeleteType.TIMESTAMP`**, which records when the row was deleted (Hibernate 7).
  - The column must exist in your migration.
```java
@Entity
@SoftDelete                                   // column: deleted boolean not null
public class ProductReview { ... }
// delete → update product_reviews set deleted=true where id=? and deleted=false and version=?
// find   → select ... from product_reviews where deleted=false and id=?
```

- **The filter is applied everywhere**:
  - `findById`, derived queries, JPQL, Criteria, `@OneToMany` collections and joins all exclude deleted rows.
  - A **native query** doesn't, so it sees all rows unless you add `where not deleted` yourself, which is also how admin or moderation views read deleted data.

- **Associations pointing at soft-deleted rows** (verified on Hibernate 7.4): Hibernate treats a soft-deleted row as if it **doesn't exist at all**, even when another entity references it through a foreign key.
  - Take ShopLite's `OrderItem`, which has a `@ManyToOne` field `product`, and suppose `Product` were annotated with `@SoftDelete` and one product was deleted. When an order item that points to that product is loaded, Hibernate first reads the `order_items` row. Then it tries to load the product with `where deleted=false and id=?` and finds **nothing**.
  - What happens next depends on the **`optional`** attribute of the `@ManyToOne` field.
  - **`optional = true`** (the default) means "an order item may have no product". Hibernate loads the order item and sets **`product` to `null`**, so `item.getProduct().getName()` throws a `NullPointerException`.
  - **`optional = false`**, as ShopLite's `OrderItem` actually declares it, means "an order item **must** have a product". Because the required product can't be found, Hibernate treats the **order item itself as not found**: `findById` returns empty, and the item silently disappears from the order.
  - A query with **`join fetch i.product`** becomes an inner join with `and p.deleted=false`, so the order item row is **dropped** from the result either way.
```java
@ManyToOne(fetch = FetchType.LAZY, optional = false)   // in OrderItem
private Product product;
// Product is @SoftDelete and soft-deleted → orderItemRepository.findById(id) returns Optional.empty()
// with optional = true instead              → item loads, item.getProduct() == null
```
  - That's why `@SoftDelete` is a bad fit for entities that **history references**: old orders would lose their items or show null products.

- **For referenced data, use a business status instead**:
  - Products are usually **discontinued or archived** with a status column.
  - Catalog queries filter on `status = ACTIVE`, while order history still loads the product normally.
  - Soft delete is a **visibility rule for the whole app**, while a status is a **business state** that each query chooses to respect.

- **Database considerations**:
  - Deleted rows still take space and still count in **unique constraints**. Use a **partial unique index** such as `... where not deleted`, so a name can be reused after deletion.
  - Add **partial indexes** for the common "active only" queries.
  - Plan a **purge job** if rows must eventually be removed, for example for GDPR.

**Follow-ups:**

### Q: @SoftDelete vs @SQLDelete + @SQLRestriction — what's the difference?
- **`@SQLDelete`** replaces the DELETE statement with your own SQL, such as `update ... set deleted = true where id = ?`, and **`@SQLRestriction`** (formerly `@Where`) adds a fixed SQL condition to queries.
  - You write both by hand and must keep them consistent.
  - Some paths, like certain joins or bulk operations, are easy to miss.

- **`@SoftDelete`** is a single, **first-class mapping** that Hibernate applies consistently everywhere and validates.
  - It's the recommended approach on Hibernate 6.4+.
  - The manual pair is still used when you need custom SQL, such as also setting `deleted_by`.

---

### Q: How do you read or restore soft-deleted rows?
- Hibernate always hides them in entity queries, so use a **native query** or a **JDBC/`JdbcClient`** call for admin screens, reports or restore.
  - For example, `update product_reviews set deleted = false where id = ?` restores a row.

- If deleted data needs **rich querying** in the app, it's often a sign that a **status column** (ACTIVE / HIDDEN / ARCHIVED) is the better model than soft delete.

---

### Q: What are the downsides of soft delete?
- Tables **keep growing**, and every query and index carries the extra condition.
  - Unique constraints need partial indexes, and **foreign keys** still point at "deleted" rows, so the database won't stop you from referencing them.

- "Deleted" data is **still stored**, which can conflict with privacy rules like GDPR's right to erasure.
  - Teams add a **purge or anonymize job** that hard-deletes or scrubs old soft-deleted rows after a retention period.
