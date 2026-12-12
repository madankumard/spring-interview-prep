package com.shoplite.security.jwt;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

@Configuration
public class JwtConfig {

    @Bean
    RSAPublicKey jwtPublicKey(JwtProperties properties) {
        try (InputStream in = properties.publicKey().getInputStream()) {
            return RsaKeyConverters.x509().convert(in);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read JWT public key from " + properties.publicKey(), ex);
        }
    }

    @Bean
    JwtEncoder jwtEncoder(JwtProperties properties, RSAPublicKey jwtPublicKey) {
        RSAPrivateKey privateKey;
        try (InputStream in = properties.privateKey().getInputStream()) {
            privateKey = RsaKeyConverters.pkcs8().convert(in);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read JWT private key from " + properties.privateKey(), ex);
        }
        RSAKey rsaKey = new RSAKey.Builder(jwtPublicKey)
                .privateKey(privateKey)
                .keyID(properties.keyId())
                .build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsaKey)));
    }
}
