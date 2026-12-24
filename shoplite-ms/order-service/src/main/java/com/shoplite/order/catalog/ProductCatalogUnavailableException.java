package com.shoplite.order.catalog;

/** product-service could not be reached or failed (timeout, connection refused, 5xx). */
public class ProductCatalogUnavailableException extends RuntimeException {

    public ProductCatalogUnavailableException(Throwable cause) {
        super("Product catalog is unavailable", cause);
    }

    public ProductCatalogUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
