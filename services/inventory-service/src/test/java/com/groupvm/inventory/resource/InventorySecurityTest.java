package com.groupvm.inventory.resource;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InventorySecurityTest.ProbeController.class)
@Import({InventorySecurityTest.ProbeController.class, InventorySecurity.class})
class InventorySecurityTest {
    private static final String ISSUER = "https://identity.example.test/realms/inventory";
    private static final KeyPair KEY = keyPair();
    private static final KeyPair OTHER_KEY = keyPair();
    private static final HttpServer JWK_SERVER = jwkServer();
    @Autowired MockMvc mvc;

    @RestController
    static class ProbeController {
        @GetMapping("/api/v1/admin/stock/probe") String admin() { return "admin"; }
        @PutMapping("/api/v1/admin/stock/probe") String write() { return "written"; }
        @GetMapping("/api/v1/internal/availability") String internal() { return "internal"; }
        @GetMapping("/unexpected") String unexpected() { return "unexpected"; }
    }

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + JWK_SERVER.getAddress().getPort() + "/jwks");
    }

    @AfterAll static void stopJwkServer() { JWK_SERVER.stop(0); }

    @Test
    void onlySignedInventoryAdminMayReadAdminStock() throws Exception {
        mvc.perform(get("/api/v1/admin/stock/probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/stock/probe").header("Authorization", "Bearer " + token(KEY, ISSUER,
                "inventory-service", "operator", List.of("inventory_admin"), Instant.now().minusSeconds(10), Instant.now().plusSeconds(300))))
                .andExpect(status().isOk()).andExpect(content().string("admin"));
        mvc.perform(get("/api/v1/internal/availability").header("Authorization", "Bearer " + token(KEY, ISSUER,
                "inventory-service", "operator", List.of("inventory_admin"), Instant.now().minusSeconds(10), Instant.now().plusSeconds(300))))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsInvalidSignatureClaimsAndRoleWithoutLeakingToken() throws Exception {
        Instant now = Instant.now();
        for (String invalid : List.of(
                token(OTHER_KEY, ISSUER, "inventory-service", "operator", List.of("inventory_admin"), now.minusSeconds(10), now.plusSeconds(300)),
                token(KEY, "https://wrong.example.test", "inventory-service", "operator", List.of("inventory_admin"), now.minusSeconds(10), now.plusSeconds(300)),
                token(KEY, ISSUER, "catalog-service", "operator", List.of("inventory_admin"), now.minusSeconds(10), now.plusSeconds(300)),
                token(KEY, ISSUER, "inventory-service", "operator", List.of("inventory_admin"), now.minusSeconds(600), now.minusSeconds(300)),
                token(KEY, ISSUER, "inventory-service", "operator", List.of("inventory_admin"), now.plusSeconds(300), now.plusSeconds(600)),
                token(KEY, ISSUER, "inventory-service", " ", List.of("inventory_admin"), now.minusSeconds(10), now.plusSeconds(300)))) {
            var result = mvc.perform(get("/api/v1/admin/stock/probe").header("Authorization", "Bearer " + invalid))
                    .andExpect(status().isUnauthorized()).andReturn();
            org.junit.jupiter.api.Assertions.assertFalse(result.getResponse().getContentAsString().contains(invalid));
        }
        mvc.perform(get("/api/v1/admin/stock/probe").header("Authorization", "Bearer " + token(KEY, ISSUER,
                "inventory-service", "operator", List.of("catalog_admin"), now.minusSeconds(10), now.plusSeconds(300))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void deniesUnlistedRouteEvenToAdministrator() throws Exception {
        mvc.perform(get("/unexpected").header("Authorization", "Bearer " + token(KEY, ISSUER,
                "inventory-service", "operator", List.of("inventory_admin"), Instant.now().minusSeconds(10), Instant.now().plusSeconds(300))))
                .andExpect(status().isForbidden()).andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void problemsAndSuccessesCarryServerCorrelationAndOversizeJsonIsRejected() throws Exception {
        var unauthorized = mvc.perform(get("/api/v1/admin/stock/probe")
                        .header("X-Correlation-ID", "attacker-controlled"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.correlationId").isNotEmpty()).andReturn().getResponse();
        String unauthorizedId = unauthorized.getHeader("X-Correlation-ID");
        org.junit.jupiter.api.Assertions.assertNotNull(unauthorizedId);
        org.junit.jupiter.api.Assertions.assertNotEquals("attacker-controlled", unauthorizedId);
        org.junit.jupiter.api.Assertions.assertEquals(java.util.UUID.fromString(unauthorizedId).toString(), unauthorizedId);

        String bearer = token(KEY, ISSUER, "inventory-service", "operator", List.of("inventory_admin"),
                Instant.now().minusSeconds(10), Instant.now().plusSeconds(300));
        mvc.perform(get("/api/v1/admin/stock/probe").header("Authorization", "Bearer " + bearer))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("X-Correlation-ID"));
        mvc.perform(put("/api/v1/admin/stock/probe").header("Authorization", "Bearer " + bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("x".repeat(65_537)))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
        mvc.perform(put("/api/v1/admin/stock/probe").header("Authorization", "Bearer " + bearer)
                        .header("Content-Type", "broken").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    private static String token(KeyPair pair, String issuer, String audience, String subject,
                                List<String> roles, Instant nbf, Instant exp) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject(subject)
                .issueTime(Date.from(Instant.now().minusSeconds(30)))
                .notBeforeTime(Date.from(nbf)).expirationTime(Date.from(exp))
                .claim("resource_access", Map.of("inventory-service", Map.of("roles", roles))).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("inventory-test-key").build(), claims);
        jwt.sign(new RSASSASigner(pair.getPrivate()));
        return jwt.serialize();
    }

    private static KeyPair keyPair() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static HttpServer jwkServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            var key = new RSAKey.Builder((java.security.interfaces.RSAPublicKey) KEY.getPublic())
                    .keyID("inventory-test-key").build();
            byte[] body = ("{\"keys\":[" + key.toJSONString() + "]}").getBytes(StandardCharsets.UTF_8);
            server.createContext("/jwks", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            server.start();
            return server;
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
