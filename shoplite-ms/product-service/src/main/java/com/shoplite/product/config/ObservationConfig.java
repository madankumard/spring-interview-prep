package com.shoplite.product.config;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.observation.ClientRequestObservationContext;

@Configuration
public class ObservationConfig {

    /**
     * The Eureka client uses Boot's instrumented RestClient.Builder, so every heartbeat and registry fetch
     * would start its own trace. Keep a client call only when it is part of a request (it has a parent).
     */
    @Bean
    ObservationPredicate skipBackgroundClientCalls() {
        return (name, context) -> !(context instanceof ClientRequestObservationContext)
                || context.getParentObservation() != null;
    }
}
