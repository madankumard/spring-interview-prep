package com.shoplite.order.catalog;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.BasicCredentials;
import com.shoplite.order.TestcontainersConfiguration;
import com.shoplite.order.serviceauth.ServiceTokenProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;
import org.wiremock.spring.InjectWireMock;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// the real ProductCatalog, HTTP client, Jackson, retry and circuit breaker, against fake HTTP servers
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@EnableWireMock({
        @ConfigureWireMock(name = "product-service",
                baseUrlProperties = "spring.http.serviceclient.product-service.base-url"),
        @ConfigureWireMock(name = "auth-service",
                baseUrlProperties = "spring.http.serviceclient.auth-service.base-url")
})
class ProductCatalogWireMockTest {

    private static final UUID RESERVATION_ID = UUID.fromString("7c1e4d2a-9b3f-4a6e-8d5c-2f1a0b9e3c74");
    private static final String RESERVATIONS = "/api/products/reservations";
    private static final String RESERVATION = RESERVATIONS + "/" + RESERVATION_ID;

    @InjectWireMock("product-service")
    private WireMockServer productService;

    @InjectWireMock("auth-service")
    private WireMockServer authService;

    @Autowired
    private ProductCatalog catalog;

    @Autowired
    private ServiceTokenProvider serviceTokens;

    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    @BeforeEach
    void startFromAClosedCircuitAndNoCachedToken() {
        // all tests share one context: failures of one test must not open the circuit for the next
        circuitBreakers.circuitBreaker("productService").reset();
        serviceTokens.invalidate();
    }

    @AfterEach
    void clearCustomer() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void reserveSendsTheItemsWithTheCustomerTokenAndReadsTheSnapshot() {
        signInCustomer("customer-token");
        productService.stubFor(post(RESERVATIONS).willReturn(okJson("""
                [{"productId": 1, "name": "Wireless Mouse", "unitPrice": 24.99}]
                """)));

        List<ReservedProduct> reserved = catalog.reserve(RESERVATION_ID, List.of(new StockReservationRequest.Line(1L, 2)));

        assertThat(reserved).containsExactly(new ReservedProduct(1L, "Wireless Mouse", new BigDecimal("24.99")));
        productService.verify(postRequestedFor(urlEqualTo(RESERVATIONS))
                .withHeader("Authorization", equalTo("Bearer customer-token"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("""
                        {"reservationId": "%s", "items": [{"productId": 1, "quantity": 2}]}
                        """.formatted(RESERVATION_ID))));
    }

    @Test
    void outOfStockAnswerIsPassedOnAndNotRetried() {
        productService.stubFor(post(RESERVATIONS).willReturn(aResponse()
                .withStatus(409)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"status": 409, "title": "Conflict", "detail": "Only 3 left of product 4"}
                        """)));

        assertThatThrownBy(() -> catalog.reserve(RESERVATION_ID, List.of(new StockReservationRequest.Line(4L, 5))))
                .isInstanceOf(ProductReservationRejectedException.class)
                .hasMessage("Only 3 left of product 4");
        productService.verify(1, postRequestedFor(urlEqualTo(RESERVATIONS)));
    }

    @Test
    void serverErrorIsRetriedUntilProductServiceAnswers() {
        productService.stubFor(post(RESERVATIONS).inScenario("flaky").whenScenarioStateIs(STARTED)
                .willReturn(serviceUnavailable()).willSetStateTo("second"));
        productService.stubFor(post(RESERVATIONS).inScenario("flaky").whenScenarioStateIs("second")
                .willReturn(serverError()).willSetStateTo("recovered"));
        productService.stubFor(post(RESERVATIONS).inScenario("flaky").whenScenarioStateIs("recovered")
                .willReturn(okJson("""
                        [{"productId": 1, "name": "Wireless Mouse", "unitPrice": 24.99}]
                        """)));

        List<ReservedProduct> reserved = catalog.reserve(RESERVATION_ID, List.of(new StockReservationRequest.Line(1L, 2)));

        assertThat(reserved).hasSize(1);
        productService.verify(3, postRequestedFor(urlEqualTo(RESERVATIONS)));   // 503, 500, then 200
    }

    @Test
    void slowProductServiceTimesOutAndIsReportedUnavailable() {
        // answers after 1.5s; the client gives up after the read-timeout of 1s
        productService.stubFor(post(RESERVATIONS).willReturn(okJson("[]").withFixedDelay(1500)));

        assertThatThrownBy(() -> catalog.reserve(RESERVATION_ID, List.of(new StockReservationRequest.Line(1L, 2))))
                .isInstanceOf(ProductCatalogUnavailableException.class);
        productService.verify(3, postRequestedFor(urlEqualTo(RESERVATIONS)));   // max-attempts: 3
    }

    @Test
    void releaseLogsInAsTheServiceAndSendsItsOwnToken() {
        signInCustomer("customer-token");   // must not be relayed: the release always uses the service token
        stubServiceLogin("service-token");
        productService.stubFor(delete(RESERVATION).willReturn(noContent()));

        catalog.release(RESERVATION_ID);

        authService.verify(postRequestedFor(urlEqualTo("/api/auth/token"))
                .withBasicAuth(new BasicCredentials("order-service", "test-pass")));
        productService.verify(deleteRequestedFor(urlEqualTo(RESERVATION))
                .withHeader("Authorization", equalTo("Bearer service-token")));
    }

    @Test
    void rejectedServiceTokenIsDroppedAndTheRetryLogsInAgain() {
        stubServiceLogin("service-token");
        productService.stubFor(delete(RESERVATION).inScenario("token").whenScenarioStateIs(STARTED)
                .willReturn(unauthorized()).willSetStateTo("accepted"));
        productService.stubFor(delete(RESERVATION).inScenario("token").whenScenarioStateIs("accepted")
                .willReturn(noContent()));

        catalog.release(RESERVATION_ID);

        authService.verify(2, postRequestedFor(urlEqualTo("/api/auth/token")));   // cached token dropped after the 401
        productService.verify(2, deleteRequestedFor(urlEqualTo(RESERVATION)));
    }

    @Test
    void releaseOfAReservationProductServiceNeverSawIsNotAnError() {
        stubServiceLogin("service-token");
        productService.stubFor(delete(RESERVATION).willReturn(notFound()));

        catalog.release(RESERVATION_ID);

        productService.verify(1, deleteRequestedFor(urlEqualTo(RESERVATION)));
    }

    private void stubServiceLogin(String token) {
        authService.stubFor(post("/api/auth/token").willReturn(okJson("""
                {"access_token": "%s", "expires_in": 900}
                """.formatted(token))));
    }

    // what the resource server puts in the SecurityContext for a customer's request
    private static void signInCustomer(String tokenValue) {
        Jwt jwt = Jwt.withTokenValue(tokenValue).header("alg", "RS256").subject("alice").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
