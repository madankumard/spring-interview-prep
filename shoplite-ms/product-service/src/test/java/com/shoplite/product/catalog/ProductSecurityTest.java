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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

// same slice, imports and mocks as ProductControllerTest: Spring reuses that cached context
@WebMvcTest(ProductController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class,
        ProblemResponseWriter.class})
class ProductSecurityTest {

    private static final UUID RESERVATION_ID = UUID.fromString("7f1c2d9e-4b6a-4c1e-9a0f-3d2b5e8c7a10");

    @Autowired
    private MockMvcTester mvc;

    // built by Boot from spring.security.oauth2.resourceserver.jwt.authorities-claim-name / authority-prefix
    @Autowired
    private JwtAuthenticationConverter jwtAuthenticationConverter;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private StockReservationService reservations;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void serviceTokenWithStockReleaseCanReleaseAReservation() {
        given(reservations.release(RESERVATION_ID)).willReturn(true);

        // jwt(): an authenticated JwtAuthenticationToken, no signature, no JwtDecoder call
        assertThat(mvc.delete().uri("/api/products/reservations/{id}", RESERVATION_ID)
                .with(jwt().jwt(token -> token.subject("order-service"))
                        .authorities(new SimpleGrantedAuthority("stock:release"))))
                .hasStatus(HttpStatus.NO_CONTENT);

        verify(reservations).release(RESERVATION_ID);
    }

    @Test
    void clerkTokenCannotReleaseStock() {
        assertThat(mvc.delete().uri("/api/products/reservations/{id}", RESERVATION_ID)
                .with(jwt().jwt(token -> token.subject("clerk"))
                        .authorities(new SimpleGrantedAuthority("order:create"))))
                .hasStatus(HttpStatus.FORBIDDEN)
                // ProblemResponseWriter adds ;charset=UTF-8
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.type").isEqualTo("https://api.shoplite.com/problems/forbidden");

        verifyNoInteractions(reservations);
    }

    @Test
    void releaseWithoutTokenIsA401() {
        assertThat(mvc.delete().uri("/api/products/reservations/{id}", RESERVATION_ID))
                .hasStatus(HttpStatus.UNAUTHORIZED);

        verifyNoInteractions(reservations);
    }

    @Test
    void permissionsAreReadFromTheAuthoritiesClaim() {
        given(reservations.release(RESERVATION_ID)).willReturn(true);

        // the claim as auth-service writes it, turned into authorities by the app's own converter
        assertThat(mvc.delete().uri("/api/products/reservations/{id}", RESERVATION_ID)
                .with(jwt().jwt(token -> token.subject("order-service")
                                .claim("authorities", List.of("ROLE_SERVICE", "stock:release")))
                        .authorities(token -> jwtAuthenticationConverter.convert(token).getAuthorities())))
                .hasStatus(HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = "admin", authorities = "product:write")
    void adminCanDeleteAProduct() {
        // no .with(csrf()): CSRF is off in SecurityConfig, so a stateless API client never sends a token
        assertThat(mvc.delete().uri("/api/products/{id}", 5L))
                .hasStatus(HttpStatus.NO_CONTENT);

        verify(productService).deleteProduct(5L);
    }

    @Test
    @WithMockUser(username = "clerk", authorities = "order:create")
    void clerkCannotDeleteAProduct() {
        assertThat(mvc.delete().uri("/api/products/{id}", 5L))
                .hasStatus(HttpStatus.FORBIDDEN);

        verifyNoInteractions(productService);
    }
}
