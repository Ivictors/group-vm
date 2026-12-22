package com.groupvm.inventory.infra;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogCredentialsTest {
    private HttpServer server;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> form = new AtomicReference<>();
    private final AtomicInteger delayMillis = new AtomicInteger();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            form.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try { Thread.sleep(delayMillis.get()); } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = "{\"access_token\":\"catalog-service-token\",\"token_type\":\"Bearer\",\"expires_in\":300}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
    }

    @AfterEach void stop() { server.stop(0); }

    @Test
    void managerObtainsClientCredentialsTokenAndCachesIt() {
        var manager = new CatalogOAuthConfiguration().catalogAuthorizedClientManager(
                tokenUri(), "inventory-service", "local-test-secret", 1000, 500, true);
        var request = OAuth2AuthorizeRequest.withClientRegistrationId("catalog")
                .principal("inventory-service").build();
        var authorized = manager.authorize(request);
        assertNotNull(authorized);
        assertEquals("catalog-service-token", authorized.getAccessToken().getTokenValue());
        assertEquals("Basic " + java.util.Base64.getEncoder().encodeToString(
                "inventory-service:local-test-secret".getBytes(StandardCharsets.UTF_8)), authorization.get());
        org.junit.jupiter.api.Assertions.assertTrue(form.get().contains("grant_type=client_credentials"));
        assertEquals("catalog-service-token", manager.authorize(request).getAccessToken().getTokenValue());
    }

    @Test
    void tokenEndpointTimeoutFailsClosed() {
        delayMillis.set(1500);
        var manager = new CatalogOAuthConfiguration().catalogAuthorizedClientManager(
                tokenUri(), "inventory-service", "local-test-secret", 1000, 500, true);
        var failure = assertThrows(RuntimeException.class, () -> manager.authorize(OAuth2AuthorizeRequest
                .withClientRegistrationId("catalog").principal("inventory-service").build()));
        Throwable cause = failure;
        boolean timedOut = false;
        while (cause != null) {
            timedOut |= cause instanceof java.net.http.HttpTimeoutException
                    || cause instanceof java.net.SocketTimeoutException;
            cause = cause.getCause();
        }
        assertTrue(timedOut, "Expected token endpoint timeout, not an unrelated authorization failure: " + failure);
    }

    private String tokenUri() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/token"; }

    @Test
    void rejectsPlaintextTokenEndpointUnlessExplicitlyAllowed() {
        assertThrows(IllegalArgumentException.class, () -> new CatalogOAuthConfiguration()
                .catalogAuthorizedClientManager(tokenUri(), "inventory-service", "local-test-secret", 1000, 500, false));
        assertNotNull(new CatalogOAuthConfiguration().catalogAuthorizedClientManager(
                "https://identity.example.test/token", "inventory-service", "local-test-secret", 1000, 500, false));
    }
}
