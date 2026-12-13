package com.shoplite.security.jwt;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.stereotype.Service;

@Service
public class AuthTokenService {

    private static final Logger log = LoggerFactory.getLogger(AuthTokenService.class);

    private final JwtTokenService jwtTokenService;
    private final RefreshTokenService refreshTokenService;
    private final UserDetailsService userDetailsService;
    private final JwtProperties properties;

    public AuthTokenService(JwtTokenService jwtTokenService,
                            RefreshTokenService refreshTokenService,
                            UserDetailsService userDetailsService,
                            JwtProperties properties) {
        this.jwtTokenService = jwtTokenService;
        this.refreshTokenService = refreshTokenService;
        this.userDetailsService = userDetailsService;
        this.properties = properties;
    }

    public TokenResponse login(Authentication authentication) {
        String accessToken = jwtTokenService.issueAccessToken(authentication);
        String refreshToken = refreshTokenService.issue(authentication.getName());
        return toResponse(accessToken, refreshToken);
    }

    public TokenResponse refresh(String rawRefreshToken) {
        RefreshTokenService.RotatedRefreshToken rotated = refreshTokenService.rotate(rawRefreshToken);

        // reload: picks up role changes and blocks disabled/locked users
        UserDetails user = userDetailsService.loadUserByUsername(rotated.username());
        if (!user.isEnabled() || !user.isAccountNonLocked()) {
            refreshTokenService.revokeAll(user.getUsername());
            log.warn("Refresh refused for '{}': account disabled or locked", user.getUsername());
            throw new InvalidRefreshTokenException("Account disabled or locked");
        }

        Authentication authentication =
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        return toResponse(jwtTokenService.issueAccessToken(authentication), rotated.refreshToken());
    }

    public void logout(String username) {
        refreshTokenService.revokeAll(username);
    }

    private TokenResponse toResponse(String accessToken, String refreshToken) {
        return new TokenResponse(accessToken, "Bearer", properties.accessTokenTtl().toSeconds(), refreshToken);
    }
}