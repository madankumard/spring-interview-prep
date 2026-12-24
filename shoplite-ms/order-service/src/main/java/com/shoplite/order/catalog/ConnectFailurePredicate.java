package com.shoplite.order.catalog;

import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.util.function.Predicate;

/**
 * Retry rule for POST /api/products/reservations.
 * The call is not idempotent, so only failures where the request never reached product-service
 * (connection refused, connect timeout) are retried. A read timeout or a 5xx is NOT retried:
 * product-service may already have committed the reservation.
 */
public class ConnectFailurePredicate implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable throwable) {
        for(Throwable current = throwable; current != null; current = current.getCause()) {
            if(current instanceof ConnectException || current instanceof HttpConnectTimeoutException){
                return true;
            }
        }
        return false;
    }
}
