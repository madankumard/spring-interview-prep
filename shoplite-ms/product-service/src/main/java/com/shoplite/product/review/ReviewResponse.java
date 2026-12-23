package com.shoplite.product.review;

import java.util.UUID;

public record ReviewResponse(UUID id, Long productId, int rating, String comment) {

    static ReviewResponse from(Long productId, ProductReview review){
        return new ReviewResponse(review.getId(), productId, review.getRating(), review.getComment());
    }
}
