package com.shoplite.order.serviceauth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;

/**
 * order-service's own access token, for calls made without a customer (the outbox relay).
 * Cached until shortly before it expires, so auth-service sees one login per token lifetime, not one per call.
 */
@Component
public class ServiceTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenProvider.class);

    // renew a little early: a token that expires while the request is on its way would get a 401
    private static final Duration RENEW_BEFORE_EXPIRY = Duration.ofSeconds(30);

    private final AuthTokenClient authTokenClient;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();

    private volatile CachedToken cached;

    public ServiceTokenProvider(AuthTokenClient authTokenClient, Clock clock) {
        this.authTokenClient = authTokenClient;
        this.clock = clock;
    }

    public String accessToken(){
        CachedToken current = cached;
        if(current != null && current.isUsableAt(clock.instant())) {
            return current.value();
        }
        lock.lock();
        try {
            // another thread may have renewed it while this one waited for the lock
            current = cached;
            if(current == null || !current.isUsableAt(clock.instant())) {
                AuthTokenClient.TokenResponse response = authTokenClient.issueToken();
                Instant renewAt = clock.instant().plusSeconds(response.expiresIn()).minus(RENEW_BEFORE_EXPIRY);
                current = new CachedToken(response.accessToken(),  renewAt);
                cached = current;
                log.info("Obtained a service token from auth-service (expires in {}s)", response.expiresIn());
            }
            return current.value();
        }finally {
            lock.unlock();
        }
    }

    /** product-service rejected the token (401): forget it, so the next call logs in again. */
    public void invalidate() {
        cached = null;
    }

    private record CachedToken(String value, Instant renewAt) {

        boolean isUsableAt(Instant now) {
            return now.isBefore(renewAt);
        }
    }
}