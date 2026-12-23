package com.shoplite.product.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.accept.ApiVersionDeprecationHandler;
import org.springframework.web.accept.StandardApiVersionDeprecationHandler;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.net.URI;
import java.time.ZonedDateTime;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final HandlerLoggingInterceptor handlerLoggingInterceptor;

    public WebConfig(HandlerLoggingInterceptor handlerLoggingInterceptor) {
        this.handlerLoggingInterceptor = handlerLoggingInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(handlerLoggingInterceptor).addPathPatterns("/api/**");
    }

    @Bean
    public ApiVersionDeprecationHandler apiVersionDeprecationHandler() {
        StandardApiVersionDeprecationHandler handler = new StandardApiVersionDeprecationHandler();
        handler.configureVersion("1")
                .setDeprecationDate(ZonedDateTime.parse("2026-11-01T00:00:00Z"))
                .setSunsetDate(ZonedDateTime.parse("2027-06-30T00:00:00Z"))
                .setDeprecationLink(URI.create("https://api.shoplite.com/docs/migration/v2"));

        return handler;
    }
}
