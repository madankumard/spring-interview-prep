package com.shoplite.product;

import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Repository
public class ProductRepository {

    private final Map<Long, Product> store = new ConcurrentHashMap<>(Map.of(
            1L, new Product(1L, "Keyboard", new BigDecimal("49.99"), new BigDecimal("22.00")),
            2L, new Product(2L, "Mouse", new BigDecimal("19.99"), new BigDecimal("6.50"))
    ));

    private final AtomicLong nextId = new AtomicLong(3);

    public List<Product> findAll() {
        return List.copyOf(store.values());
    }

    public Optional<Product> findById(Long id) {
        return Optional.ofNullable(store.get(id));
    }

    public Product save(Product product) {
        Long id = product.id() != null ? product.id() : nextId.getAndIncrement();
        Product saved = new Product(id, product.name(), product.price(), product.costPrice());
        store.put(id, saved);
        return saved;
    }

    public boolean deleteById(Long id) {
        return store.remove(id) != null;
    }
}