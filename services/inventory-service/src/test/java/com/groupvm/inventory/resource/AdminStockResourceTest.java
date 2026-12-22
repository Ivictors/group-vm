package com.groupvm.inventory.resource;

import com.groupvm.inventory.application.AdminStockService;
import com.groupvm.inventory.application.CatalogProductArchivedException;
import com.groupvm.inventory.application.CatalogProductNotFoundException;
import com.groupvm.inventory.application.CatalogUnavailableException;
import com.groupvm.inventory.application.IdempotencyConflictException;
import com.groupvm.inventory.application.RegistrationConflictException;
import com.groupvm.inventory.application.StockNotFoundException;
import com.groupvm.inventory.domain.InsufficientUnreservedStockException;
import com.groupvm.inventory.application.StockService;
import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.domain.StockMovement;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminStockResource.class)
@Import(InventorySecurity.class)
class AdminStockResourceTest {
    @Autowired MockMvc mvc;
    @MockBean AdminStockService service;
    @MockBean JwtDecoder decoder;
    private final UUID productId = UUID.randomUUID();

    @Test
    void registrationUsesValidatedSubjectAndReturnsCreatedThenReplay() throws Exception {
        authorize();
        Stock stock = Stock.register(productId, 5);
        when(service.register(productId, 5, "operator-123"))
                .thenReturn(new StockService.RegistrationResult(stock, true))
                .thenReturn(new StockService.RegistrationResult(stock, false));
        for (int status : List.of(201, 200)) {
            mvc.perform(put("/api/v1/admin/stock/{productId}", productId)
                            .header("Authorization", "Bearer valid")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":5}"))
                    .andExpect(status().is(status))
                    .andExpect(jsonPath("$.productId").value(productId.toString()))
                    .andExpect(jsonPath("$.onHand").value(5))
                    .andExpect(jsonPath("$.available").value(5));
        }
        verify(service, org.mockito.Mockito.times(2)).register(productId, 5, "operator-123");
    }

    @Test
    void adjustmentRequiresUuidKeyAndRejectsInvalidBodyBeforeService() throws Exception {
        authorize();
        UUID key = UUID.randomUUID();
        when(service.adjust(eq(productId), eq(-2L), eq("damage"), eq("operator-123"), eq(key)))
                .thenReturn(new Stock(productId, 5, 3, 0, 1));
        mvc.perform(post("/api/v1/admin/stock/{productId}/adjustments", productId)
                        .header("Authorization", "Bearer valid").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"delta\":-2,\"reason\":\"damage\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.onHand").value(3));
        verify(service).adjust(productId, -2, "damage", "operator-123", key);
        mvc.perform(post("/api/v1/admin/stock/{productId}/adjustments", productId)
                        .header("Authorization", "Bearer valid")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"delta\":0,\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsCoercedNumbersAndUndeclaredFieldsBeforeBusinessLogic() throws Exception {
        authorize();
        for (String body : List.of("{\"quantity\":1.5}", "{\"quantity\":5,\"actor\":\"forged\"}")) {
            mvc.perform(put("/api/v1/admin/stock/{productId}", productId)
                            .header("Authorization", "Bearer valid")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        for (String body : List.of("{\"delta\":-1.5,\"reason\":\"damage\"}",
                "{\"delta\":-1,\"reason\":\"damage\",\"actor\":\"forged\"}")) {
            mvc.perform(post("/api/v1/admin/stock/{productId}/adjustments", productId)
                            .header("Authorization", "Bearer valid")
                            .header("Idempotency-Key", UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void readsExactStockWithoutCallingCatalog() throws Exception {
        authorize();
        when(service.get(productId)).thenReturn(new Stock(productId, 5, 5, 2, 0));
        mvc.perform(get("/api/v1/admin/stock/{productId}", productId)
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reserved").value(2))
                .andExpect(jsonPath("$.available").value(3));
    }

    @Test
    void reservedStockConflictIs409WhileMalformedDeltaIs400() throws Exception {
        authorize();
        UUID key = UUID.randomUUID();
        when(service.adjust(productId, -4, "damage", "operator-123", key))
                .thenThrow(new InsufficientUnreservedStockException());
        mvc.perform(post("/api/v1/admin/stock/{productId}/adjustments", productId)
                        .header("Authorization", "Bearer valid").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"delta\":-4,\"reason\":\"damage\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("insufficient_unreserved_stock"));
        mvc.perform(post("/api/v1/admin/stock/{productId}/adjustments", productId)
                        .header("Authorization", "Bearer valid").header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"delta\":0,\"reason\":\"damage\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void movementsAreBoundedPagedAndNewestFirst() throws Exception {
        authorize();
        var movement = StockMovement.initial(productId, 5, "operator-123", Instant.parse("2026-01-01T00:00:00Z"));
        when(service.movements(productId, 0, 20))
                .thenReturn(new AdminStockService.MovementPage(List.of(movement), 0, 20, 1));
        var response = mvc.perform(get("/api/v1/admin/stock/{productId}/movements", productId)
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].type").value("INITIAL"))
                .andExpect(jsonPath("$.totalElements").value(1)).andReturn().getResponse();
        var item = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(response.getContentAsString()).path("items").get(0);
        org.junit.jupiter.api.Assertions.assertFalse(item.has("reason"));
        org.junit.jupiter.api.Assertions.assertFalse(item.has("reservationId"));
        var adjustment = StockMovement.adjustment(productId, -2, "damage", "operator-123",
                Instant.parse("2026-01-01T00:01:00Z"));
        when(service.movements(productId, 1, 20))
                .thenReturn(new AdminStockService.MovementPage(List.of(adjustment), 1, 20, 2));
        var adjustmentResponse = mvc.perform(get("/api/v1/admin/stock/{productId}/movements?page=1", productId)
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].reason").value("damage"))
                .andReturn().getResponse();
        var adjustmentItem = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(adjustmentResponse.getContentAsString()).path("items").get(0);
        org.junit.jupiter.api.Assertions.assertFalse(adjustmentItem.has("reservationId"));
        mvc.perform(get("/api/v1/admin/stock/{productId}/movements?size=101", productId)
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/admin/stock/{productId}/movements?page=-1", productId)
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/admin/stock/{productId}/movements?page=1001", productId)
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void typedFailuresUseContractStatusCodeAndCorrelation() throws Exception {
        authorize();
        when(service.get(productId)).thenThrow(new StockNotFoundException(productId));
        mvc.perform(get("/api/v1/admin/stock/{productId}", productId)
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("stock_not_found"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
        when(service.register(productId, 5, "operator-123")).thenThrow(new RegistrationConflictException());
        mvc.perform(put("/api/v1/admin/stock/{productId}", productId)
                        .header("Authorization", "Bearer valid").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":5}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("duplicate_registration"));
        when(service.register(productId, 6, "operator-123")).thenThrow(new CatalogProductArchivedException());
        mvc.perform(put("/api/v1/admin/stock/{productId}", productId)
                        .header("Authorization", "Bearer valid").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":6}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("product_archived"));
        when(service.register(productId, 7, "operator-123")).thenThrow(new CatalogProductNotFoundException());
        mvc.perform(put("/api/v1/admin/stock/{productId}", productId)
                        .header("Authorization", "Bearer valid").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":7}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("product_not_found"));
        when(service.register(productId, 8, "operator-123")).thenThrow(new CatalogUnavailableException());
        mvc.perform(put("/api/v1/admin/stock/{productId}", productId)
                        .header("Authorization", "Bearer valid").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":8}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("dependency_unavailable"));
    }

    private void authorize() {
        when(decoder.decode("valid")).thenReturn(Jwt.withTokenValue("valid")
                .header("alg", "RS256").issuer("https://identity.example.test")
                .subject("operator-123").issuedAt(Instant.now().minusSeconds(10))
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("aud", List.of("inventory-service"))
                .claim("resource_access", Map.of("inventory-service", Map.of("roles", List.of("inventory_admin"))))
                .build());
    }
}
