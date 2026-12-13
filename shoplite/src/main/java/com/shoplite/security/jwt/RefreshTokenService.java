package com.shoplite.security.jwt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

@Service
@Transactional
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final int TOKEN_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();
    private final RefreshTokenRepository repository;
    private final JwtProperties jwtProperties;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository repository, JwtProperties jwtProperties, Clock clock) {
        this.repository = repository;
        this.jwtProperties = jwtProperties;
        this.clock = clock;
    }

    public record RotatedRefreshToken(String username, String refreshToken) {
    }

    public String issue(String username) {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        Instant now = Instant.now(clock);
        repository.save(new RefreshToken(hash(rawToken), username, now,
                now.plus(jwtProperties.refreshTokenTtl())));
        return rawToken;
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public RotatedRefreshToken rotate(String rawToken) {
        Instant now = Instant.now(clock);
        RefreshToken current = repository.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new InvalidRefreshTokenException("Unknown refresh token"));

        if (current.isRevoked()) {
            int revoked = repository.revokeAllActive(current.getUsername(), now);
            log.warn("Refresh token reuse detected for '{}' (token id {}): revoked {} active token(s)",
                    current.getUsername(), current.getId(), revoked);
            throw new InvalidRefreshTokenException("Refresh token was already used");
        }
        if (current.isExpired(now)) {
            throw new InvalidRefreshTokenException("Refresh token expired");
        }

        current.revoke(now);
        String next = issue(current.getUsername());
        log.info("Rotated refresh token {} for '{}'", current.getId(), current.getUsername());
        return new RotatedRefreshToken(current.getUsername(), next);
    }

    public int revokeAll(String username) {
        int revoked = repository.revokeAllActive(username, Instant.now(clock));
        log.info("Revoked {} refresh token(s) for '{}'", revoked, username);
        return revoked;
    }

    private static String hash(String rawToken) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }
}
