package com.shoplite.product.catalog;

import java.math.BigDecimal;

public interface ProductLookup {
    Long getId();
    String getName();
    BigDecimal getPrice();
}
