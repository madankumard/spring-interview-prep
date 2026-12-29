package com.shoplite.order.serviceauth;

import com.shoplite.order.serviceauth.AuthTokenClient.TokenResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.boot.test.json.JacksonTester;
import tools.jackson.databind.exc.MismatchedInputException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@JsonTest
class TokenResponseJsonTest {

    @Autowired
    private JacksonTester<TokenResponse> json;

    @Test
    void readsTheTokenResponseOfAuthService() throws Exception {
        // the exact body auth-service sends: token_type and refresh_token aren't mapped here
        String body = """
                {
                  "access_token": "eyJhbGciOiJSUzI1NiJ9.payload.signature",
                  "token_type": "Bearer",
                  "expires_in": 900,
                  "refresh_token": "3f6c1a52-refresh"
                }
                """;

        TokenResponse token = json.parseObject(body);

        assertThat(token.accessToken()).isEqualTo("eyJhbGciOiJSUzI1NiJ9.payload.signature");
        assertThat(token.expiresIn()).isEqualTo(900);
    }

    @Test
    void rejectsABodyWithoutExpiresIn() {
        // camelCase names don't match @JsonProperty, so expires_in is missing for the primitive long
        String body = """
                { "accessToken": "eyJhbGciOiJSUzI1NiJ9.payload.signature", "expiresIn": 900 }
                """;

        assertThatThrownBy(() -> json.parseObject(body))
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Cannot map `null` into type `long`");
    }
}
