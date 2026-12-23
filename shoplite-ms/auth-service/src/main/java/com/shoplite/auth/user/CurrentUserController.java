package com.shoplite.auth.user;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/me")
public class CurrentUserController {

    @GetMapping
    public CurrentUserResponse me(){
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return CurrentUserResponse.from(authentication);
    }

    @GetMapping("/token")
    public TokenRolesResponse token(@AuthenticationPrincipal Jwt jwt) {
        return  TokenRolesResponse.from(jwt);
    }

    public record CurrentUserResponse(String username,
                                      boolean authenticated,
                                      boolean anonymous,
                                      List<String> authorities,
                                      String authenticationType,
                                      String thread) {

        static CurrentUserResponse from(Authentication authentication) {
            return new CurrentUserResponse(
                    authentication.getName(),
                    authentication.isAuthenticated(),
                    authentication instanceof AnonymousAuthenticationToken,
                    authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList(),
                    authentication.getClass().getSimpleName(),
                    Thread.currentThread().toString());
        }
    }

    public record TokenRolesResponse(String authorizationServer,
                                     String resourceOwner,
                                     List<String> resourceServers,
                                     String client,
                                     String scope,
                                     String tokenId,
                                     Instant issuedAt,
                                     Instant expiresAt){

        static TokenRolesResponse from(Jwt jwt) {
            String client = jwt.hasClaim("azp") ? jwt.getClaimAsString("azp") : jwt.getClaimAsString("client_id");

            return new TokenRolesResponse(
                    jwt.getClaimAsString("iss"),
                    jwt.getSubject(),
                    jwt.getAudience(),
                    client,
                    jwt.getClaimAsString("scope"),
                    jwt.getId(),
                    jwt.getIssuedAt(),
                    jwt.getExpiresAt());
        }
    }
}
