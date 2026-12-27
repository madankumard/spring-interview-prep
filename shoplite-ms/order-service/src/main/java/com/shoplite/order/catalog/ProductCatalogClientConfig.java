package com.shoplite.order.catalog;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

@Configuration
@ImportHttpServices(group = ProductCatalogClientConfig.GROUP, types = ProductCatalogClient.class)
public class ProductCatalogClientConfig {

    static final String GROUP = "product-service";

    /**
     * Token relay: a call to product-service carries the caller's own access token,
     * so product-service authorizes the real user (order:create) and audits who reserved the stock.
     * A call that already sets Authorization (the stock release, with order-service's service token) keeps it.
     */
    @Bean
    RestClientHttpServiceGroupConfigurer productServiceTokenRelay() {
        return groups -> groups.filterByName(GROUP).forEachClient((group, builder) ->
                builder.requestInterceptor((request, body, execution) -> {
                    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
                    if (!request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION)
                            && authentication instanceof JwtAuthenticationToken jwtAuthentication) {
                        request.getHeaders().setBearerAuth(jwtAuthentication.getToken().getTokenValue());
                    }
                    return execution.execute(request, body);
                }));
    }
}
