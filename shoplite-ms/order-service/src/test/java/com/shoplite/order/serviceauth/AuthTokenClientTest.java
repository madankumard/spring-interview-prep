package com.shoplite.order.serviceauth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.restclient.test.autoconfigure.RestClientTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

// client slice: only the RestClient infrastructure, the auth-service client and its config; no HTTP traffic at all
@RestClientTest(properties = "spring.http.serviceclient.auth-service.base-url=http://auth-service")
@Import(AuthServiceClientConfig.class)
// the slice leaves out the HTTP service client auto-configuration that applies spring.http.serviceclient.*
@ImportAutoConfiguration({HttpServiceClientPropertiesAutoConfiguration.class, HttpServiceClientAutoConfiguration.class})
class AuthTokenClientTest {

    @Autowired
    private AuthTokenClient client;

    @Autowired
    private MockRestServiceServer server;

    @Test
    void logsInWithTheServiceAccountAndReadsTheToken() {
        String basicAuth = "Basic " + HttpHeaders.encodeBasicAuth("order-service", "test-pass", StandardCharsets.UTF_8);
        server.expect(requestTo("http://auth-service/api/auth/token"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, basicAuth))
                .andRespond(withSuccess("""
                        {"access_token": "service-token", "expires_in": 900}
                        """, MediaType.APPLICATION_JSON));

        AuthTokenClient.TokenResponse token = client.issueToken();

        assertThat(token.accessToken()).isEqualTo("service-token");
        assertThat(token.expiresIn()).isEqualTo(900);
        server.verify();   // fails if an expected request was never sent
    }

    @Test
    void wrongServicePasswordIsA401() {
        server.expect(requestTo("http://auth-service/api/auth/token"))
                .andRespond(withUnauthorizedRequest());

        assertThatThrownBy(client::issueToken).isInstanceOf(HttpClientErrorException.Unauthorized.class);
    }
}
