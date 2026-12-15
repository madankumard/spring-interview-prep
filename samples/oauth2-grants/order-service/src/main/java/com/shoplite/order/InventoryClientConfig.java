package com.shoplite.order;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

@Configuration
public class InventoryClientConfig {

    // registration ids from application.yaml
    private static final String USER_REGISTRATION_ID = "shoplite";       // clerk's token (Authorization Code)
    private static final String SERVICE_REGISTRATION_ID = "inventory";   // order-service's own token (Client Credentials)

    // looks up a stored token, refreshes it when expired, or fetches a new client_credentials token
    @Bean
    OAuth2AuthorizedClientManager authorizedClientManager(ClientRegistrationRepository clientRegistrations,
                                                          OAuth2AuthorizedClientService authorizedClientService) {
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(clientRegistrations, authorizedClientService);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .authorizationCode()    // user token: obtained at login, already stored
                .refreshToken()         // user token: renewed with the refresh token after 5 min
                .clientCredentials()    // service token: fetched on demand
                .build());
        return manager;
    }

    // calls inventory-service ON BEHALF OF the logged-in user, with the user's access token
    @Bean
    RestClient userInventoryRestClient(RestClient.Builder builder,
                                       OAuth2AuthorizedClientManager authorizedClientManager,
                                       @Value("${inventory.base-url}") String baseUrl) {
        return inventoryRestClient(builder, authorizedClientManager, baseUrl, USER_REGISTRATION_ID);
    }

    // calls inventory-service AS order-service itself, with its own client_credentials token
    @Bean
    RestClient serviceInventoryRestClient(RestClient.Builder builder,
                                          OAuth2AuthorizedClientManager authorizedClientManager,
                                          @Value("${inventory.base-url}") String baseUrl) {
        return inventoryRestClient(builder, authorizedClientManager, baseUrl, SERVICE_REGISTRATION_ID);
    }

    private static RestClient inventoryRestClient(RestClient.Builder builder,
                                                  OAuth2AuthorizedClientManager authorizedClientManager,
                                                  String baseUrl,
                                                  String registrationId) {
        // before each call: get the token for this registration and add "Authorization: Bearer ..."
        OAuth2ClientHttpRequestInterceptor interceptor = new OAuth2ClientHttpRequestInterceptor(authorizedClientManager);
        interceptor.setClientRegistrationIdResolver(request -> registrationId);
        return builder.clone()
                .baseUrl(baseUrl)
                .requestInterceptor(interceptor)
                .build();
    }
}
