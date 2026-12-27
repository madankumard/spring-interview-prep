package com.shoplite.auth.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.*;

@Service
public class JpaUserDetailsService implements UserDetailsService, UserDetailsPasswordService {

    private static final Logger log = LoggerFactory.getLogger(JpaUserDetailsService.class);

    private static final String ROLE_PREFIX = "ROLE_";

    private static final Map<String, Set<String>> PERMISSIONS_BY_ROLE = Map.of(
            "USER",Set.of("order:create", "review:create"),
            "ADMIN", Set.of("product:write","order:cancel","payment:read"),
            // machine accounts (order-service's outbox relay): only what the service-to-service calls need
            "SERVICE", Set.of("stock:release"));

    private final AppUserRepository appUserRepository;
    private final Clock clock;

    public JpaUserDetailsService(AppUserRepository appUserRepository, Clock clock) {
        this.appUserRepository = appUserRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        log.debug("Loading user '{}' from app_users", username);
        AppUser user = appUserRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));

        Set<String> authorities = toAuthorities(user.getRoles());
        log.debug("User '{}' granted authorities {}", username, authorities);

        return User.withUsername(user.getUsername())
                .password(user.getPasswordHash())
                .authorities(authorities.toArray(String[]::new))
                .disabled(!user.isEnabled())
                // admin lock OR temporary brute-force lock -> LockedException before the password is checked
                .accountLocked(user.isLockedAt(clock.instant()))
                .build();
    }

    @Override
    @Transactional
    public UserDetails updatePassword(UserDetails user, String newEncodedPassword) {
        AppUser appUser = appUserRepository.findByUsername(user.getUsername())
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + user.getUsername()));
        appUser.changePasswordHash(newEncodedPassword);
        log.info("Upgraded password hash for '{}' to the current encoding", user.getUsername());
        return User.withUserDetails(user).password(newEncodedPassword).build();
    }

    private Set<String> toAuthorities(Set<String> roles) {
        Set<String> authorities = new LinkedHashSet<>();
        for(String role : roles) {
            authorities.add(ROLE_PREFIX + role);
            authorities.addAll(PERMISSIONS_BY_ROLE.getOrDefault(role, Set.of()));
        }
        return authorities;
    }
}
