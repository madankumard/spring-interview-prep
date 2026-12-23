package com.shoplite.auth.protection;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.shoplite.auth.security.ProblemResponseWriter;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final String name;
    private final RateLimitProperties.Limit limit;
    private final ProblemResponseWriter problemWriter;
    // one bucket per client IP; idle clients expire, so memory can't grow forever
    private final Cache<String, Bucket> bucketsByClient;

    public RateLimitFilter(String name, RateLimitProperties.Limit limit, ProblemResponseWriter problemWriter) {
        this.name = name;
        this.limit = limit;
        this.problemWriter = problemWriter;
        this.bucketsByClient = Caffeine.newBuilder()
                .expireAfterAccess(limit.period().multipliedBy(2))
                .maximumSize(limit.maxTrackedClients())
                .build();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // behind a proxy this is the real client only with server.forward-headers-strategy configured
        String clientIp = request.getRemoteAddr();
        Bucket bucket = bucketsByClient.get(clientIp, ip -> newBucket());
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);

        response.setHeader("X-RateLimit-Limit", String.valueOf(limit.capacity()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(probe.getRemainingTokens()));

        if (probe.isConsumed()) {
            filterChain.doFilter(request, response);
            return;
        }

        long retryAfterSeconds = Math.ceilDiv(probe.getNanosToWaitForRefill(), NANOS_PER_SECOND);
        log.warn("Rate limit '{}' exceeded by {} on {} {}; retry in {}s",
                name, clientIp, request.getMethod(), request.getRequestURI(), retryAfterSeconds);
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        problemWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS, "rate-limit-exceeded",
                "Too many requests. Try again in " + retryAfterSeconds + " seconds.");
    }

    // greedy refill: tokens come back gradually (10 per minute = 1 every 6 seconds), not all at once
    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(limit.capacity())
                        .refillGreedy(limit.capacity(), limit.period())
                        .build())
                .build();
    }
}