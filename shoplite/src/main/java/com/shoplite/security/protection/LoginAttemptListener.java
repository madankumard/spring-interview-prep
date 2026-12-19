package com.shoplite.security.protection;

import com.shoplite.security.AppUser;
import com.shoplite.security.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Component
public class LoginAttemptListener {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptListener.class);

    private final AppUserRepository appUserRepository;
    private final LoginProtectionProperties properties;
    private final Clock clock;

    public LoginAttemptListener(AppUserRepository appUserRepository, LoginProtectionProperties properties, Clock clock) {
        this.appUserRepository = appUserRepository;
        this.properties = properties;
        this.clock = clock;
    }

    // wrong password (or unknown user: then no row is found and nothing happens)
    @EventListener
    @Transactional
    public void onBadCredentials(AuthenticationFailureBadCredentialsEvent event) {
        if(!isPasswordLogin(event.getAuthentication())){
            return;
        }
        String username = event.getAuthentication().getName();
        appUserRepository.findForUpdateByUsername(username).ifPresent(user -> {
            boolean lockedNow = user.registerFailedLogin(clock.instant(),
                    properties.maxFailedAttempts(), properties.lockDuration());
            if(lockedNow) {
                log.warn("Locked '{}' until {} after {} failed logins",
                        username, user.getLockedUntil(), properties.maxFailedAttempts());
            } else {
                log.info("Failed login {} of {} for '{}'",
                        user.getFailedLoginAttempts(), properties.maxFailedAttempts(), username);
            }
        });
    }

    @EventListener
    @Transactional
    public void onSuccess(AuthenticationSuccessEvent event) {
        if(!isPasswordLogin(event.getAuthentication())){
            return;
        }
        appUserRepository.findForUpdateByUsername(event.getAuthentication().getName())
                .ifPresent(AppUser::registerSuccessfulLogin);
    }

    // ignore JWT authentications: they also raise events, on every API call
    private static boolean isPasswordLogin(Authentication authentication) {
        return authentication instanceof UsernamePasswordAuthenticationToken;
    }
}
