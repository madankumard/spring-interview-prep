package com.shoplite.product.review;

import com.shoplite.product.catalog.Product;
import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "product_reviews")
public class ProductReview {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private int rating;

    @Column(length = 500)
    private String comment;

    @Version
    private Long version;

    protected ProductReview() {}

    public ProductReview(Product product, int rating, String comment) {
        this.id = UUID.randomUUID();
        this.product = product;
        this.rating = rating;
        this.comment = comment;
    }

    public UUID getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public int getRating() {
        return rating;
    }

    public String getComment() {
        return comment;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ProductReview other)) {
            return false;
        }
        return id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
