package com.shoplite.product.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    List<ProductLookup> findTop10ByNameContainingIgnoreCaseOrderByName(String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Product> findForUpdateById(Long id);

    @Modifying(flushAutomatically=true,  clearAutomatically=true)
    @Query("""
            update Product p
            set p.price = round(p.price * :factor,2)
            where lower(p.name) like lower(concat('%', :name, '%'))
            """)
    int adjustPrices(String name, BigDecimal factor);
}