package com.shoplite.product.catalog;

public class ProductNotFoundException extends RuntimeException{

    private final Long productId;

    public ProductNotFoundException(Long productId) {
        super("Product id " + productId + " not found");
        this.productId = productId;
    }

    public Long getProductId() {
        return productId;
    }
}
