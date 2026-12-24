package com.shoplite.product.config;

import com.shoplite.product.catalog.ProductDetails;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    public static final String PRODUCTS_CACHE = "products";

    @Bean
    RedisCacheManagerBuilderCustomizer productsCacheCustomizer() {
        return builder -> builder
                // TTL and key prefix come from spring.cache.redis.*; only the value format is changed here
                .withCacheConfiguration(PRODUCTS_CACHE, builder.cacheDefaults()
                        .serializeValuesWith(SerializationPair.fromSerializer(
                                new JacksonJsonRedisSerializer<>(ProductDetails.class))))
                // puts and evictions run after the DB transaction commits, never before
                .transactionAware();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        // Redis down = slower reads, not failed requests: log the error and fall through to the database
        return new LoggingCacheErrorHandler(CacheConfig.class.getName(), false);
    }
}
