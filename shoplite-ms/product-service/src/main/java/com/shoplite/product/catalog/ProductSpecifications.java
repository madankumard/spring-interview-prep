package com.shoplite.product.catalog;

import org.springframework.data.jpa.domain.PredicateSpecification;

import java.math.BigDecimal;
import java.util.Locale;

public final class ProductSpecifications {

    private ProductSpecifications() {
    }
    public static PredicateSpecification<Product> nameContains(String name) {
        if(name == null || name.isBlank()) {
            return PredicateSpecification.unrestricted();
        }
        String pattern = "%" + name.trim().toLowerCase(Locale.ROOT) + "%";
        return (from, cb) -> cb.like(cb.lower(from.get("name")), pattern);
    }

    public static PredicateSpecification<Product> priceAtLeast(BigDecimal min) {
        if(min == null){
            return PredicateSpecification.unrestricted();
        }
        return (from, cb) -> cb.greaterThanOrEqualTo(from.<BigDecimal>get("price"),min);
    }

    public static PredicateSpecification<Product> priceAtMost(BigDecimal max) {
        if (max == null) {
            return PredicateSpecification.unrestricted();
        }
        return (from, cb) -> cb.lessThanOrEqualTo(from.<BigDecimal>get("price"), max);
    }

    public static PredicateSpecification<Product> inStock(Boolean inStock) {
        if (inStock == null) {
            return PredicateSpecification.unrestricted();
        }
        return inStock
                ? (from, cb) -> cb.greaterThan(from.<Integer>get("stockQuantity"), 0)
                : (from, cb) -> cb.equal(from.get("stockQuantity"), 0);
    }
}
