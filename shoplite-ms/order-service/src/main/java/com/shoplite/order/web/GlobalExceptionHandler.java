package com.shoplite.order.web;

import com.shoplite.order.catalog.ProductCatalogUnavailableException;
import com.shoplite.order.catalog.ProductReservationRejectedException;
import com.shoplite.order.payment.PaymentDeclinedException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // how long the productService circuit stays open: a client retrying sooner would be rejected again
    private final Duration catalogRetryAfter;

    public GlobalExceptionHandler(
            @Value("${resilience4j.circuitbreaker.instances.productService.wait-duration-in-open-state}")
            Duration catalogRetryAfter) {
        this.catalogRetryAfter = catalogRetryAfter;
    }

    @ExceptionHandler(ProductReservationRejectedException.class)
    public ResponseEntity<ProblemDetail> handleReservationRejected(ProductReservationRejectedException ex) {
        // pass product-service's answer through unchanged (404 product not found, 409 out of stock)
        ProblemDetail problem = ex.getProblem();
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }

    @ExceptionHandler(ProductCatalogUnavailableException.class)
    public ResponseEntity<ProblemDetail> handleCatalogUnavailable(ProductCatalogUnavailableException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Orders cannot be placed right now because the product catalog is unavailable. Please try again later.");
        problem.setType(URI.create("https://api.shoplite.com/problems/catalog-unavailable"));
        problem.setTitle("Service unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(catalogRetryAfter.toSeconds()))
                .body(problem);
    }

    @ExceptionHandler(PaymentDeclinedException.class)
    public ProblemDetail handlePaymentDeclined(PaymentDeclinedException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.PAYMENT_REQUIRED, ex.getMessage());
        problem.setType(URI.create("https://api.shoplite.com/problems/payment-declined"));
        problem.setTitle("Payment declined");
        problem.setProperty("reference", ex.getReference());
        return problem;
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleConcurrentModification(OptimisticLockingFailureException ex) {
        log.warn("Optimistic locking conflict: {}", ex.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The resource was changed by someone else. Reload it and try again.");
        problem.setType(URI.create("https://api.shoplite.com/problems/concurrent-modification"));
        problem.setTitle("Concurrent modification");
        return problem;
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                            HttpHeaders headers,
                                                                            HttpStatusCode status,
                                                                            WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));

        ProblemDetail problem = ex.getBody();
        problem.setType(URI.create("https://api.shoplite.com/problems/validation-failed"));
        problem.setTitle("Validation failed");
        problem.setDetail("One or more fields are invalid");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    public void rethrowSecurityException(RuntimeException ex) {
        // let ExceptionTranslationFilter decide between 401 (anonymous) and 403 (logged in)
        throw ex;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleException(Exception ex) {
        log.error("Unexpected error: ", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred. Please try again later.");
        problem.setTitle("Internal Server Error");
        return problem;
    }
}
