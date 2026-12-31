package com.shoplite.order.catalog;

import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import au.com.dius.pact.core.model.annotations.PactDirectory;
import com.shoplite.order.serviceauth.ServiceTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.imperative.ImperativeHttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.restclient.test.autoconfigure.AutoConfigureMockRestServiceServer;
import org.springframework.boot.restclient.test.autoconfigure.RestClientTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static au.com.dius.pact.consumer.dsl.LambdaDsl.newJsonArrayMinLike;
import static au.com.dius.pact.consumer.dsl.LambdaDsl.newJsonBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

// Consumer side of the contract: what order-service sends to product-service and what it relies on in the answer.
// Every passing test writes its interaction into ../pacts/order-service-product-service.json.
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "product-service", port = "9991")
@PactDirectory("../pacts")
// client slice with real HTTP: the Pact mock server on port 9991 plays product-service
@RestClientTest(properties = "spring.http.serviceclient.product-service.base-url=http://localhost:9991")
@AutoConfigureMockRestServiceServer(enabled = false)
// the HTTP client and service client auto-configuration the slice leaves out: spring.http.* applies as in production
@ImportAutoConfiguration({HttpClientAutoConfiguration.class, ImperativeHttpClientAutoConfiguration.class,
        HttpServiceClientPropertiesAutoConfiguration.class, HttpServiceClientAutoConfiguration.class})
@Import({ProductCatalogClientConfig.class, ProductCatalog.class})
class ProductCatalogPactTest {

    private static final UUID RESERVATION_ID = UUID.fromString("3b2f7a10-6c4d-4e8a-9f1b-0d5c2e7a9b31");

    @Autowired
    private ProductCatalog catalog;

    @MockitoBean
    private ServiceTokenProvider serviceTokens;

    @AfterEach
    void clearCustomer() {
        SecurityContextHolder.clearContext();
    }

    @Pact(consumer = "order-service")
    V4Pact reserveProductsInStock(PactDslWithProvider builder) {
        return builder
                .given("products 1 and 3 are in stock")
                .uponReceiving("a stock reservation for products 1 and 3")
                    .method("POST")
                    .path("/api/products/reservations")
                    .matchHeader("Authorization", "Bearer .+", "Bearer customer-token")
                    .matchHeader("Content-Type", "application/json.*", "application/json")
                    .body(newJsonBody(request -> {
                        request.uuid("reservationId", RESERVATION_ID);
                        request.minArrayLike("items", 1, item -> {
                            item.integerType("productId", 1);
                            item.integerType("quantity", 2);
                        });
                    }).build())
                .willRespondWith()
                    .status(200)
                    .matchHeader("Content-Type", "application/json.*", "application/json")
                    // only the fields order-service reads, matched by type: product-service may add more
                    .body(newJsonArrayMinLike(1, product -> product.object(item -> {
                        item.integerType("productId", 1);
                        item.stringType("name", "Wireless Mouse");
                        item.decimalType("unitPrice", new BigDecimal("24.99"));
                    })).build())
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "order-service")
    V4Pact reserveMoreThanInStock(PactDslWithProvider builder) {
        return builder
                .given("product 4 has only 3 in stock")
                .uponReceiving("a stock reservation for more than is in stock")
                    .method("POST")
                    .path("/api/products/reservations")
                    .matchHeader("Authorization", "Bearer .+", "Bearer customer-token")
                    .matchHeader("Content-Type", "application/json.*", "application/json")
                    .body(newJsonBody(request -> {
                        request.uuid("reservationId", RESERVATION_ID);
                        request.minArrayLike("items", 1, item -> {
                            item.integerType("productId", 4);
                            item.integerType("quantity", 5);
                        });
                    }).build())
                .willRespondWith()
                    .status(409)
                    .matchHeader("Content-Type", "application/problem\\+json.*", "application/problem+json")
                    .body(newJsonBody(problem -> {
                        problem.integerType("status", 409);
                        problem.stringType("detail", "Product 4 has only 3 in stock, requested 5");
                    }).build())
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "order-service")
    V4Pact releaseReservation(PactDslWithProvider builder) {
        return builder
                .given("reservation 3b2f7a10-6c4d-4e8a-9f1b-0d5c2e7a9b31 exists")
                .uponReceiving("a release of a stock reservation")
                    .method("DELETE")
                    .path("/api/products/reservations/" + RESERVATION_ID)
                    .matchHeader("Authorization", "Bearer .+", "Bearer service-token")
                .willRespondWith()
                    .status(204)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "reserveProductsInStock")
    void reservesAndReadsTheProductSnapshot() {
        signInCustomer();

        List<ReservedProduct> reserved = catalog.reserve(RESERVATION_ID, List.of(new StockReservationRequest.Line(1L, 2)));

        assertThat(reserved).containsExactly(new ReservedProduct(1L, "Wireless Mouse", new BigDecimal("24.99")));
    }

    @Test
    @PactTestFor(pactMethod = "reserveMoreThanInStock")
    void outOfStockBecomesARejectionWithProductServicesDetail() {
        signInCustomer();

        assertThatThrownBy(() -> catalog.reserve(RESERVATION_ID, List.of(new StockReservationRequest.Line(4L, 5))))
                .isInstanceOf(ProductReservationRejectedException.class)
                .hasMessage("Product 4 has only 3 in stock, requested 5");
    }

    @Test
    @PactTestFor(pactMethod = "releaseReservation")
    void releasesWithTheServiceToken() {
        given(serviceTokens.accessToken()).willReturn("service-token");

        catalog.release(RESERVATION_ID);
    }

    // what the resource server puts in the SecurityContext for a customer's request: the token relay forwards it
    private static void signInCustomer() {
        Jwt jwt = Jwt.withTokenValue("customer-token").header("alg", "RS256").subject("alice").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
