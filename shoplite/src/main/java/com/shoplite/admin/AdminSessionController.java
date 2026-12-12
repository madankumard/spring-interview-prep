package com.shoplite.admin;

import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
}
