package com.shoplite.product.catalog;

import com.shoplite.product.security.ProblemResponseWriter;
import com.shoplite.product.security.RestAccessDeniedHandler;
import com.shoplite.product.security.RestAuthenticationEntryPoint;
import com.shoplite.product.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@WebMvcTest(ProductController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class,
        ProblemResponseWriter.class})
class ProductControllerTest {

    @Autowired
    private MockMvcTester mvc;

    // the controller's dependencies: Mockito mocks registered as beans in the slice's context
    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private StockReservationService reservations;

    // SecurityConfig's .jwt() needs a JwtDecoder; the mock keeps auth-service's JWKS out of the test
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void returnsTheProductFromTheService() {
        given(productService.getProductDetails(4L)).willReturn(monitor());

        assertThat(mvc.get().uri("/api/products/{id}", 4L))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo("""
                        { "id": 4, "name": "27-inch Monitor", "price": 249.00, "stockQuantity": 8, "version": 0 }
                        """);

        verify(productService).getProductDetails(4L);
    }

    @Test
    void unknownProductIsA404Problem() {
        given(productService.getProductDetails(99L)).willThrow(new ProductNotFoundException(99L));

        assertThat(mvc.get().uri("/api/products/{id}", 99L))
                .hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .isLenientlyEqualTo("""
                        { "title": "Product not found", "status": 404, "productId": 99 }
                        """);
    }

    @Test
    void createWithoutTokenIsRejectedBeforeTheService() {
        assertThat(mvc.post().uri("/api/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "name": "Webcam", "price": 59.90 }
                        """))
                .hasStatus(HttpStatus.UNAUTHORIZED);

        verifyNoInteractions(productService);
    }

    @Test
    void apiVersion2ReturnsThePriceWithItsCurrency() {
        given(productService.getProductDetails(4L)).willReturn(monitor());

        assertThat(mvc.get().uri("/api/products/{id}", 4L).header("API-Version", "2"))
                .hasStatusOk()
                .bodyJson()
                .isLenientlyEqualTo("""
                        { "id": 4, "price": { "amount": 249.00, "currency": "USD" }, "audit": { "createdBy": "system" } }
                        """);
    }

    @Test
    void apiVersion1IsMarkedDeprecated() {
        given(productService.getProductDetails(4L)).willReturn(monitor());

        // no API-Version header: the default version 1, which WebConfig deprecates
        assertThat(mvc.get().uri("/api/products/{id}", 4L))
                .hasStatusOk()
                .headers()
                .containsHeaders("Deprecation", "Sunset", "Link");
    }

    @Test
    void lowercaseCurrencyIsRejectedBeforeTheService() {
        assertThat(mvc.get().uri("/api/products/{id}/price", 4L).param("currency", "usd"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);

        verifyNoInteractions(productService);
    }

    @Test
    void returnsXmlWhenTheClientAsksForIt() {
        given(productService.getProductDetails(4L)).willReturn(monitor());

        assertThat(mvc.get().uri("/api/products/{id}", 4L).accept(MediaType.APPLICATION_XML))
                .hasStatusOk()
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_XML)
                .bodyText()
                .contains("<name>27-inch Monitor</name>");
    }

    private static ProductDetails monitor() {
        Instant seeded = Instant.parse("2026-12-01T09:00:00Z");
        return new ProductDetails(4L, "27-inch Monitor", new BigDecimal("249.00"), 8, 0L,
                seeded, "system", seeded, "system");
    }
}
