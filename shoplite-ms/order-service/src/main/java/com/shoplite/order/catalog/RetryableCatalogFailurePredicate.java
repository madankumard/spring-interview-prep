package com.shoplite.order.catalog;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

import java.util.function.Predicate;

/**
 * Retry rule for the productService calls. Both are idempotent, keyed by the reservation id:
 * a retried reserve gets the first result back, a retried release is a no-op 204.
 * So every "unavailable" failure is retried (connect error, read timeout, 5xx), but not an open circuit:
 * the breaker rejects the call without trying, so a retry would only fail again.
 */
public class RetryableCatalogFailurePredicate implements Predicate<Throwable>{

    @Override
    public boolean test(Throwable throwable) {
        if (!(throwable instanceof ProductCatalogUnavailableException)) {
            return false;   // 404/409 business answers and everything else: retrying gives the same result
        }
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (current instanceof CallNotPermittedException) {
                return false;
            }
        }
        return true;
    }
}
