package com.shoplite.admin;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/admin")
public class AdminSessionController {

    @GetMapping("/session")
    public Map<String, Object> currentSession(Authentication authentication, HttpSession session) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", authentication.getName());
        body.put("authorities", authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList());
        body.put("sessionId", session.getId());
        body.put("createdId", Instant.ofEpochMilli(session.getCreationTime()));
        body.put("lastAccessedAt", Instant.ofEpochMilli(session.getLastAccessedTime()));
        body.put("maxInactiveInterval", session.getMaxInactiveInterval());
        return body;
    }

    // for JavaScript clients: the token they must echo back in the X-CSRF-TOKEN header
    @GetMapping("/csrf")
    public CsrfTokenResponse csrfToken(CsrfToken csrfToken) {
        return new CsrfTokenResponse(csrfToken.getHeaderName(), csrfToken.getParameterName(), csrfToken.getToken());
    }

    // state-changing call authenticated by the session cookie -> CsrfFilter requires a valid token
    @PostMapping("/session/timeout")
    public Map<String, Object> changeSessionTimeout(@Valid @RequestBody SessionTimeoutRequest request,
                                                    HttpSession session) {
        session.setMaxInactiveInterval((int) Duration.ofMinutes(request.minutes()).toSeconds());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sessionId", session.getId());
        body.put("maxInactiveInterval", session.getMaxInactiveInterval());
        return body;
    }

    public record CsrfTokenResponse(String headerName, String parameterName, String token) {
    }
}
