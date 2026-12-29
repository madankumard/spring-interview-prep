package com.shoplite.product.catalog;

import com.shoplite.product.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class ProductApiIntegrationTest {

    // bound to http://localhost:<random port>: every call goes through real Tomcat
    @Autowired
    private RestTestClient client;

    @Test
    void readsASeededProductThroughTheWholeStack() {
        // V2__seed_products.sql inserted product 4 when Flyway migrated the container's database
        client.get().uri("/api/products/{id}", 4)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists("X-Request-Id")
                .expectBody()
                .jsonPath("$.name").isEqualTo("27-inch Monitor")
                .jsonPath("$.stockQuantity").isEqualTo(8);
    }

    @Test
    void unknownProductIsA404ProblemFromTheRealDatabaseLookup() {
        client.get().uri("/api/products/{id}", 999)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.title").isEqualTo("Product not found")
                .jsonPath("$.productId").isEqualTo(999);
    }

    @Test
    void createWithoutTokenGetsABearerChallenge() {
        client.post().uri("/api/products")
                .contentType(MediaType.APPLICATION_JSON)
                .body("""
                        { "name": "Webcam", "price": 59.90 }
                        """)
                .exchange()
                .expectStatus().isUnauthorized()
                // Security 7 adds resource_metadata="<this server>/.well-known/oauth-protected-resource" (RFC 9728)
                .expectHeader().valueMatches("WWW-Authenticate", "Bearer resource_metadata=.*")
                .expectBody()
                .jsonPath("$.type").isEqualTo("https://api.shoplite.com/problems/unauthorized");
    }
}
