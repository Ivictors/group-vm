package com.groupvm.catalog.resource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.groupvm.catalog.application.ProductService;
import com.groupvm.catalog.domain.Product;
import com.groupvm.testing.CatalogHttpTestApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(classes = CatalogHttpTestApplication.class,
        properties = "management.endpoint.health.validate-group-membership=false",
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AdminJsonBodyLimitHttpTest {
    private static final int LIMIT = 64 * 1024;
    private static final String ADMIN = "/api/v1/admin/products";
    private static final String VALID = """
            {"sku":"SIZE-01","name":"Chair","price":{"currency":"BRL","amount":"129.90"},
            "weightGrams":4500,"lengthCm":55,"widthCm":50,"heightCm":90}
            """;
    private static final String MARKER = "private-body-marker";

    @LocalServerPort int port;
    @Autowired ObjectMapper mapper;
    @MockBean ProductService service;
    @MockBean JwtDecoder jwtDecoder;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void tokens() {
        when(jwtDecoder.decode("admin-token")).thenReturn(jwt("admin-token", true));
        when(jwtDecoder.decode("reader-token")).thenReturn(jwt("reader-token", false));
    }

    @Test
    void rejectsBodyOverLimitWithContentLengthBeforeApplication(CapturedOutput logs) throws Exception {
        String body = padded(VALID + MARKER, LIMIT + 1);
        var response = send("POST", ADMIN, body, "admin-token", true);
        assertTooLarge(response, logs);
        verifyNoInteractions(service);
    }

    @Test
    void rejectsChunkedBodyOverLimitBeforeApplication(CapturedOutput logs) throws Exception {
        String body = padded(VALID + MARKER, LIMIT + 1);
        var response = send("PATCH", ADMIN + "/" + UUID.randomUUID(), body, "admin-token", false);
        assertTooLarge(response, logs);
        verifyNoInteractions(service);
    }

    @Test
    void exactLimitReachesNormalValidatedFlow() throws Exception {
        Product product = new Product("SIZE-01", "Chair", null, new BigDecimal("129.90"),
                4500, BigDecimal.valueOf(55), BigDecimal.valueOf(50), BigDecimal.valueOf(90));
        when(service.create(any(), eq("user"))).thenReturn(product);
        var response = send("POST", ADMIN, padded(VALID, LIMIT), "admin-token", true);
        assertEquals(201, response.statusCode(), response.body());
        verify(service).create(any(), eq("user"));
    }

    @Test
    void exactLimitAlsoPassesWithChunkedTransfer() throws Exception {
        UUID id = UUID.randomUUID();
        Product product = new Product("SIZE-01", "Chair", null, new BigDecimal("129.90"),
                4500, BigDecimal.valueOf(55), BigDecimal.valueOf(50), BigDecimal.valueOf(90));
        when(service.update(eq(id), any(), eq("user"))).thenReturn(product);
        var response = send("PATCH", ADMIN + "/" + id, padded("{\"description\":\"Updated\"}", LIMIT),
                "admin-token", false);
        assertEquals(200, response.statusCode(), response.body());
        verify(service).update(eq(id), any(), eq("user"));
    }

    @Test
    void countsUtf8BytesRatherThanCharacters(CapturedOutput logs) throws Exception {
        String body = VALID.replace("Chair", "\u00E9".repeat(LIMIT / 2));
        assertTrue(body.length() < LIMIT);
        assertTrue(body.getBytes(StandardCharsets.UTF_8).length > LIMIT);
        assertTooLarge(send("POST", ADMIN, body, "admin-token", true), logs);
        verifyNoInteractions(service);
    }

    @Test
    void oversizedBodiesDoNotChangeAuthenticationAndAuthorizationResults() throws Exception {
        String body = padded(VALID, LIMIT + 1);
        assertEquals(401, send("POST", ADMIN, body, null, true).statusCode());
        assertEquals(403, send("POST", ADMIN, body, "reader-token", true).statusCode());
        verifyNoInteractions(service);
    }

    private void assertTooLarge(HttpResponse<String> response, CapturedOutput logs) throws Exception {
        assertEquals(413, response.statusCode(), response.body());
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElseThrow());
        JsonNode json = mapper.readTree(response.body());
        assertEquals(413, json.path("status").asInt());
        assertEquals("Payload Too Large", json.path("title").asText());
        assertEquals("request_too_large", json.path("code").asText());
        String correlation = response.headers().firstValue("X-Correlation-ID").orElseThrow();
        assertEquals(correlation, json.path("correlationId").asText());
        assertFalse(response.body().contains(MARKER));
        assertFalse(response.body().contains("admin-token"));
        assertFalse(logs.getAll().contains(MARKER));
        assertFalse(logs.getAll().contains("admin-token"));
    }

    private HttpResponse<String> send(String method, String path, String body, String token, boolean knownLength)
            throws Exception {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        HttpRequest.BodyPublisher publisher = knownLength
                ? HttpRequest.BodyPublishers.ofByteArray(bytes)
                : HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(bytes));
        if (!knownLength) assertEquals(-1, publisher.contentLength());
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .version(HttpClient.Version.HTTP_1_1)
                .header("Content-Type", "application/json")
                .method(method, publisher);
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String padded(String json, int bytes) {
        assertTrue(json.length() <= bytes);
        return json + " ".repeat(bytes - json.length());
    }

    private static Jwt jwt(String token, boolean admin) {
        return Jwt.withTokenValue(token).header("alg", "none").claim("sub", "user")
                .claim("resource_access", Map.of("catalog-service", Map.of("roles",
                        admin ? List.of("catalog_admin") : List.of("reader")))).build();
    }

}
