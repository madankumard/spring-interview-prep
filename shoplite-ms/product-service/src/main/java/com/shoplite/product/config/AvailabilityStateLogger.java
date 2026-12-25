package com.shoplite.product.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Logs every liveness/readiness change, so a restart or a pulled-from-load-balancer moment is visible in the logs. */
@Component
public class AvailabilityStateLogger {

    private static final Logger log = LoggerFactory.getLogger(AvailabilityStateLogger.class);

    @EventListener
    public void onAvailabilityChange(AvailabilityChangeEvent<?> event) {
        log.info("Availability {} -> {}", event.getState().getClass().getSimpleName(), event.getState());
    }
}
