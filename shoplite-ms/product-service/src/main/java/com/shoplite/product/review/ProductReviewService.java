package com.shoplite.product.review;

import com.shoplite.product.catalog.Product;
import com.shoplite.product.catalog.ProductNotFoundException;
import com.shoplite.product.catalog.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductReviewService {

    private static final Logger log = LoggerFactory.getLogger(ProductReviewService.class);

    private final ProductReviewRepository reviewRepository;
    private final ProductRepository productRepository;

    public ProductReviewService(ProductReviewRepository reviewRepository, ProductRepository productRepository) {
        this.reviewRepository = reviewRepository;
        this.productRepository = productRepository;
    }

    @Transactional
    public ProductReview addReview(Long productId, CreateReviewRequest request) {
        if(!productRepository.existsById(productId)){
            throw new ProductNotFoundException(productId);
        }
        Product product = productRepository.getReferenceById(productId);
        ProductReview review = reviewRepository.save(
                new ProductReview(product, request.rating(), request.comment()));
        log.info("Added review {} for product {}", review.getId(), productId);
        return review;
    }
}
