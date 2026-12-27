package com.shoplite.order.serviceauth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

@Configuration
@ImportHttpServices(group = AuthServiceClientConfig.GROUP, types = AuthTokenClient.class)
public class AuthServiceClientConfig {

    static final String GROUP ="auth-service";

    /** order-service logs in as its own machine account (role SERVICE), not as a customer. */
    @Bean
    RestClientHttpServiceGroupConfigurer authServiceCredentials(
            @Value("${shoplite.service-auth.username}") String username,
            @Value("${shoplite.service-auth.password}") String password) {
        return groups -> groups.filterByName(GROUP).forEachClient((group, builder) ->
                builder.defaultHeaders(headers -> headers.setBasicAuth(username, password)));
    }
}
