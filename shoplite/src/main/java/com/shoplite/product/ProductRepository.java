package com.shoplite.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<ProductLookup> findTop10ByNameContainingIgnoreCaseOrderByName(String name);
}