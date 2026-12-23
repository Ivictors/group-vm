package com.groupvm.inventory.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.groupvm.inventory.application.CatalogProductArchivedException;
import com.groupvm.inventory.application.CatalogProductNotFoundException;
import com.groupvm.inventory.application.CatalogUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;

@Component
public class CatalogProductClient {
    private final RestClient http;
    private final OAuth2AuthorizedClientManager credentials;
    private final ObjectMapper mapper = new ObjectMapper();

    public CatalogProductClient(@Value("${inventory.catalog.base-url}") String baseUrl,
            OAuth2AuthorizedClientManager credentials,
            @Value("${inventory.catalog.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${inventory.catalog.read-timeout-ms:2000}") int readTimeoutMs,
            @Value("${inventory.catalog.allow-insecure-http:false}") boolean allowInsecureHttp) {
        URI uri = URI.create(baseUrl);
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null || !uri.getPath().isEmpty()
                || !("https".equals(uri.getScheme()) || (allowInsecureHttp && "http".equals(uri.getScheme())))
                || connectTimeoutMs < 1 || readTimeoutMs < 1) {
            throw new IllegalArgumentException("Invalid configured catalog endpoint or timeout");
        }
        var jdk = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var requestFactory = new JdkClientHttpRequestFactory(jdk);
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.credentials = credentials;
    }

    public void verifyRegistrable(UUID productId) {
        String token;
        try {
            var authorized = credentials.authorize(OAuth2AuthorizeRequest
                    .withClientRegistrationId("catalog").principal("inventory-service").build());
            if (authorized == null || authorized.getAccessToken() == null) throw new CatalogUnavailableException();
            token = authorized.getAccessToken().getTokenValue();
        } catch (CatalogUnavailableException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new CatalogUnavailableException(failure);
        }
        try {
            http.get().uri("/api/v1/internal/products/{productId}", productId)
                    .accept(MediaType.APPLICATION_JSON).headers(headers -> headers.setBearerAuth(token))
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 404) throw new CatalogProductNotFoundException();
                        if (status != 200) throw new CatalogUnavailableException();
                        byte[] bytes = response.getBody().readNBytes(4097);
                        if (bytes.length > 4096) throw new CatalogUnavailableException();
                        JsonNode body;
                        try { body = mapper.readTree(bytes); }
                        catch (Exception malformed) { throw new CatalogUnavailableException(malformed); }
                        if (body == null || !body.isObject() || body.size() != 2
                                || !body.path("productId").isTextual()
                                || !productId.toString().equals(body.path("productId").asText())
                                || !body.path("status").isTextual()) throw new CatalogUnavailableException();
                        switch (body.path("status").asText()) {
                            case "DRAFT", "ACTIVE" -> { return null; }
                            case "ARCHIVED" -> throw new CatalogProductArchivedException();
                            default -> throw new CatalogUnavailableException();
                        }
                    });
        } catch (CatalogProductArchivedException | CatalogProductNotFoundException | CatalogUnavailableException expected) {
            throw expected;
        } catch (RestClientException failure) {
            throw new CatalogUnavailableException(failure);
        }
    }
}
