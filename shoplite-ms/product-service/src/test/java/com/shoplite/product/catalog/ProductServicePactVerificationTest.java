package com.shoplite.product.catalog;

import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.State;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import au.com.dius.pact.provider.spring.spring7.PactVerificationSpring7Provider;
import au.com.dius.pact.provider.spring.spring7.Spring7MockMvcTestTarget;
import com.shoplite.product.security.ProblemResponseWriter;
import com.shoplite.product.security.RestAccessDeniedHandler;
import com.shoplite.product.security.RestAuthenticationEntryPoint;
import com.shoplite.product.security.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

// Provider side of the contract: replays every interaction in order-service's pact file against
// product-service's real web layer (controller, JSON, security, error handling) with the services mocked.
@Provider("product-service")
@PactFolder("../pacts")
@WebMvcTest(ProductController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class,
        ProblemResponseWriter.class})
class ProductServicePactVerificationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private StockReservationService reservations;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void replayAgainstMockMvc(PactVerificationContext context) {
        context.setTarget(new Spring7MockMvcTestTarget(mockMvc));
        // the pact carries example tokens; any token decodes to one with the authorities both endpoints need
        given(jwtDecoder.decode(anyString())).willAnswer(call -> Jwt.withTokenValue(call.getArgument(0))
                .header("alg", "RS256")
                .subject("order-service")
                .claim("authorities", List.of("order:create", "stock:release"))
                .build());
    }

    // one generated test per interaction in the pact file
    @TestTemplate
    @ExtendWith(PactVerificationSpring7Provider.class)
    void honoursTheContract(PactVerificationContext context) {
        context.verifyInteraction();
    }

    // provider states: the "given(...)" of each interaction, set up here with the service mocks

    @State("products 1 and 3 are in stock")
    void productsInStock() {
        given(reservations.reserve(any(UUID.class), any()))
                .willReturn(List.of(new ReservedProduct(1L, "Wireless Mouse", new BigDecimal("24.99"))));
    }

    @State("product 4 has only 3 in stock")
    void productFourAlmostSoldOut() {
        given(reservations.reserve(any(UUID.class), any())).willThrow(new OutOfStockException(4L, 5, 3));
    }

    @State("reservation 3b2f7a10-6c4d-4e8a-9f1b-0d5c2e7a9b31 exists")
    void reservationExists() {
        given(reservations.release(UUID.fromString("3b2f7a10-6c4d-4e8a-9f1b-0d5c2e7a9b31"))).willReturn(true);
    }
}
