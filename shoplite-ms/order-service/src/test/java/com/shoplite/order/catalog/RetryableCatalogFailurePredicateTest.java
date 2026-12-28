package com.shoplite.order.catalog;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

@DisplayName("RetryableCatalogFailurePredicate")
class RetryableCatalogFailurePredicateTest {

    private static CircuitBreaker openBreaker;

    private final RetryableCatalogFailurePredicate predicate = new RetryableCatalogFailurePredicate();

    @BeforeAll
    static void openCircuit() {
        // once for the whole class (static): every test only reads it
        openBreaker = CircuitBreaker.ofDefaults("productService");
        openBreaker.transitionToOpenState();
    }

    @Nested
    @DisplayName("retries")
    class Retries {

        static Stream<Arguments> unavailableFailures() {
            return Stream.of(
                    arguments("connection refused",
                            new ResourceAccessException("I/O error", new ConnectException("Connection refused"))),
                    arguments("read timeout",
                            new ResourceAccessException("I/O error", new HttpTimeoutException("request timed out"))),
                    arguments("503 from product-service",
                            new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE)));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("unavailableFailures")
        void productServiceUnavailable(String description, Exception cause) {
            assertThat(predicate.test(new ProductCatalogUnavailableException(cause))).isTrue();
        }
    }

    @Nested
    @DisplayName("does not retry")
    class DoesNotRetry {

        @Test
        @DisplayName("an open circuit: the breaker would reject the retry too")
        void openCircuit() {
            CallNotPermittedException rejected = CallNotPermittedException.createCallNotPermittedException(openBreaker);

            assertThat(predicate.test(new ProductCatalogUnavailableException("Product catalog circuit is open", rejected)))
                    .isFalse();
        }

        @Test
        @DisplayName("a 409 business answer: the same request gets the same answer")
        void reservationRejected() {
            ProblemDetail outOfStock = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Product 4 has only 1 in stock");

            assertThat(predicate.test(new ProductReservationRejectedException(HttpStatus.CONFLICT, outOfStock))).isFalse();
        }

        @Test
        @DisplayName("any other exception")
        void unrelatedException() {
            assertThat(predicate.test(new IllegalArgumentException("bad input"))).isFalse();
        }
    }
}
