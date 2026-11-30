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
