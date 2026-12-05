package com.shoplite.product;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    List<ProductLookup> findTop10ByNameContainingIgnoreCaseOrderByName(String name);

    @Modifying(flushAutomatically=true,  clearAutomatically=true)
    @Query("""
            update Product p
            set p.price = round(p.price * :factor,2)
            where lower(p.name) like lower(concat('%', :name, '%'))
            """)
    int adjustPrices(String name, BigDecimal factor);
}