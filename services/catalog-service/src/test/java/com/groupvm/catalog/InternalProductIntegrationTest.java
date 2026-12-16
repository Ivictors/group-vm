package com.groupvm.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.groupvm.catalog.domain.Product;
import com.groupvm.catalog.infra.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@WithMockUser(authorities = "inventory_service")
class InternalProductIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;

    @Test
    void readsPersistedLifecycleWithoutLeakingProductFields() throws Exception {
        List<UUID> created = new ArrayList<>();
        try {
            Product draft = save(created, false, false);
            Product active = save(created, true, false);
            Product archived = save(created, true, true);
            for (Product product : List.of(draft, active, archived)) {
                var body = mvc.perform(get("/api/v1/internal/products/{productId}", product.getId()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.productId").value(product.getId().toString()))
                        .andExpect(jsonPath("$.status").value(product.getStatus().name()))
                        .andReturn().getResponse().getContentAsString();
                assertEquals(2, mapper.readTree(body).size());
            }
            mvc.perform(get("/api/v1/internal/products/{productId}", UUID.randomUUID()))
                    .andExpect(status().isNotFound());
        } finally {
            for (UUID id : created) jdbc.update("DELETE FROM products WHERE id = ?", id);
        }
    }

    private Product save(List<UUID> created, boolean active, boolean archived) {
        Product product = new Product("INTERNAL-" + UUID.randomUUID(), "Chair", "Private description",
                new BigDecimal("129.90"), 4500, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE);
        if (active) product.activate();
        if (archived) product.archive();
        products.saveAndFlush(product);
        created.add(product.getId());
        return product;
    }
}
