package com.shoplite.product.catalog;

import jakarta.persistence.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProductLifecycleListener {

    private static final Logger log = LoggerFactory.getLogger(ProductLifecycleListener.class);

    @PrePersist
    void beforePersist(Product product) {
        log.debug("Product '{}' transient -> managed (id={})", product.getName(), product.getId());
    }

    @PostPersist
    void afterPersist(Product product) {
        log.debug("Product {} inserted",  product.getId());
    }

    @PostLoad
    void afterLoad(Product product) {
        log.debug("Product {} loaded -> managed", product.getId());
    }

    @PostUpdate
    void afterUpdate(Product product) {
        log.debug("Product {} updated by dirty checking", product.getId());
    }

    @PreRemove
    void beforeRemove(Product product) {
        log.debug("Product {} managed -> removed", product.getId());
    }

    @PostRemove
    void afterRemove(Product product) {
        log.debug("Product {} deleted", product.getId());
    }
}
