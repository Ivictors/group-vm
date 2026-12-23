package com.groupvm.inventory.infra;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class CatalogOAuthConfiguration {
    @Bean
    OAuth2AuthorizedClientManager catalogAuthorizedClientManager(
            @Value("${inventory.catalog.token-uri}") String tokenUri,
            @Value("${inventory.catalog.client-id}") String clientId,
            @Value("${inventory.catalog.client-secret}") String clientSecret,
            @Value("${inventory.catalog.token-connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${inventory.catalog.token-read-timeout-ms:2000}") int readTimeoutMs,
            @Value("${inventory.catalog.allow-insecure-http:false}") boolean allowInsecureHttp) {
        URI uri = URI.create(tokenUri);
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || !("https".equals(uri.getScheme()) || (allowInsecureHttp && "http".equals(uri.getScheme())))
                || clientId.isBlank() || clientSecret.isBlank() || connectTimeoutMs < 1 || readTimeoutMs < 1) {
            throw new IllegalArgumentException("Invalid catalog service credential configuration");
        }
        var registration = ClientRegistration.withRegistrationId("catalog")
                .clientId(clientId).clientSecret(clientSecret)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri(tokenUri).build();
        var registrations = new InMemoryClientRegistrationRepository(registration);
        var service = new InMemoryOAuth2AuthorizedClientService(registrations);

        var jdk = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var requestFactory = new JdkClientHttpRequestFactory(jdk);
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        RestClient tokenHttp = RestClient.builder().requestFactory(requestFactory)
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new FormHttpMessageConverter());
                    converters.add(new OAuth2AccessTokenResponseHttpMessageConverter());
                })
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler()).build();
        var tokenClient = new RestClientClientCredentialsTokenResponseClient();
        tokenClient.setRestClient(tokenHttp);
        var provider = OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials(config -> config.accessTokenResponseClient(tokenClient)).build();
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, service);
        manager.setAuthorizedClientProvider(provider);
        return manager;
    }
}
