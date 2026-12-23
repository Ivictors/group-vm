package com.groupvm.inventory.infra;

import com.groupvm.inventory.application.CatalogProductArchivedException;
import com.groupvm.inventory.application.CatalogProductNotFoundException;
import com.groupvm.inventory.application.CatalogUnavailableException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CatalogProductClientTest {
    private HttpServer server;
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<String> bearer = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicInteger delayMillis = new AtomicInteger();
    private OAuth2AuthorizedClientManager credentials;
    private CatalogProductClient client;
    private final UUID productId = UUID.randomUUID();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/internal/products", exchange -> {
            bearer.set(exchange.getRequestHeaders().getFirst("Authorization"));
            path.set(exchange.getRequestURI().getPath());
            try { Thread.sleep(delayMillis.get()); } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        credentials = mock(OAuth2AuthorizedClientManager.class);
        var registration = ClientRegistration.withRegistrationId("catalog")
                .clientId("inventory-service").clientSecret("test-only")
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri("http://127.0.0.1/token").build();
        var token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "service-token",
                Instant.now().minusSeconds(10), Instant.now().plusSeconds(300));
        when(credentials.authorize(any())).thenReturn(new OAuth2AuthorizedClient(registration, "inventory-service", token));
        client = new CatalogProductClient("http://127.0.0.1:" + server.getAddress().getPort(),
                credentials, 1000, 500, true);
        body.set(json("DRAFT"));
    }

    @AfterEach void stop() { server.stop(0); }

    @Test
    void rejectsPlaintextCatalogEndpointUnlessExplicitlyAllowed() {
        assertThrows(IllegalArgumentException.class, () -> new CatalogProductClient(
                "http://127.0.0.1:" + server.getAddress().getPort(), credentials, 1000, 500, false));
        assertNotNull(new CatalogProductClient(
                "https://catalog.example.test", credentials, 1000, 500, false));
    }

    @Test
    void acceptsOnlyMatchingDraftAndActiveAndUsesServiceBearer() {
        client.verifyRegistrable(productId);
        assertEquals("Bearer service-token", bearer.get());
        assertEquals("/api/v1/internal/products/" + productId, path.get());
        body.set(json("ACTIVE"));
        client.verifyRegistrable(productId);
    }

    @Test
    void rejectsArchivedUnknownAndInvalidCatalogContract() {
        body.set(json("ARCHIVED"));
        assertThrows(CatalogProductArchivedException.class, () -> client.verifyRegistrable(productId));
        status.set(404);
        assertThrows(CatalogProductNotFoundException.class, () -> client.verifyRegistrable(productId));
        status.set(200);
        body.set("{\"productId\":\"" + UUID.randomUUID() + "\",\"status\":\"ACTIVE\"}");
        assertThrows(CatalogUnavailableException.class, () -> client.verifyRegistrable(productId));
        body.set(json("UNKNOWN"));
        assertThrows(CatalogUnavailableException.class, () -> client.verifyRegistrable(productId));
    }

    @Test
    void timeoutAndMissingCredentialFailClosed() {
        delayMillis.set(1500);
        assertThrows(CatalogUnavailableException.class, () -> client.verifyRegistrable(productId));
        when(credentials.authorize(any())).thenReturn(null);
        assertThrows(CatalogUnavailableException.class, () -> client.verifyRegistrable(productId));
    }

    private String json(String state) {
        return "{\"productId\":\"" + productId + "\",\"status\":\"" + state + "\"}";
    }
}
