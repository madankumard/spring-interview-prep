package com.shoplite.auth.token;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.Map;

/**
 * Publishes the token-signing PUBLIC key as a JWK set. Resource servers (product-service, order-service, ...)
 * point spring.security.oauth2.resourceserver.jwt.jwk-set-uri here, pick the key by the token's "kid" header,
 * and cache it. The private key never leaves auth-service.
 */
@RestController
public class JwksController {

    private final Map<String, Object> jwkSet;

    public JwksController(RSAPublicKey jwtPublicKey, JwtProperties properties) {
        RSAKey publicJwk = new RSAKey.Builder(jwtPublicKey)
                .keyID(properties.keyId())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        this.jwkSet = new JWKSet(publicJwk).toJSONObject();   // public parts only
    }

    @GetMapping(path = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(jwkSet);
    }
}
