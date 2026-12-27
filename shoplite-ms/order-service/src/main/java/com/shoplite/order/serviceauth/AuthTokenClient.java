package com.shoplite.order.serviceauth;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/** HTTP interface client for auth-service's login; HTTP Basic credentials come from AuthServiceClientConfig. */
@HttpExchange("/api/auth")
public interface AuthTokenClient {

    @PostExchange("/token")
    TokenResponse issueToken();

    record TokenResponse(@JsonProperty("access_token") String accessToken,
                         @JsonProperty("expires_in") long expiresIn) {
    }
}
