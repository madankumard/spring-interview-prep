package com.shoplite.product.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.RoundingMode;

@Repository
public class ProductStatsQuery {

    private final JdbcClient jdbcClient;

    public ProductStatsQuery(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public ProductCatalogStats catalogStats(){
        return jdbcClient.sql("""
                SELECT count(*) AS product_count,
                       coalesce(avg(price), 0) AS average_price
                       FROM products
                """)
                .query((rs, rowNum) -> new ProductCatalogStats(rs.getLong("product_count"),
                        rs.getBigDecimal("average_price").setScale(2, RoundingMode.HALF_UP)))
                .single();
    }
}
