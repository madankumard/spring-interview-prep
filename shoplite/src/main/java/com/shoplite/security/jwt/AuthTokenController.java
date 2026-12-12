package com.shoplite.security.jwt;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthTokenController {

    private final JwtTokenService tokenService;

    public AuthTokenController(JwtTokenService tokenService) {
        this.tokenService = tokenService;
    }

    @PostMapping("/token")
    public TokenResponse token(Authentication authentication) {
        return tokenService.issueAccessToken(authentication);
    }
}
