package com.shoplite.order.catalog;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/** product-service refused the reservation (404 unknown product, 409 out of stock). */
public class ProductReservationRejectedException extends RuntimeException {

    private final ProblemDetail problem;

    public ProductReservationRejectedException(HttpStatusCode status, @Nullable ProblemDetail upstream) {
        super(upstream != null && upstream.getDetail() != null ? upstream.getDetail() : "Stock reservation rejected");
        this.problem = upstream != null ? upstream : ProblemDetail.forStatusAndDetail(status, getMessage());
    }

    public ProblemDetail getProblem() {
        return problem;
    }
}
