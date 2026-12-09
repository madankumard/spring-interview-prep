package com.shoplite.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/me")
public class CurrentUserController {

    @GetMapping
    public CurrentUserResponse me(){
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return CurrentUserResponse.from(authentication);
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
}
