package com.shoplite.order.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.concurrent.DelegatingSecurityContextRunnable;

import java.time.Clock;

@Configuration
@EnableAsync
@EnableScheduling   // OutboxRelay
public class AppConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    // @Async notification listener runs on another thread: carry the caller's SecurityContext over
    @Bean
    TaskDecorator securityContextTaskDecorator() {
        return task -> DelegatingSecurityContextRunnable.create(task, null);
    }
}
