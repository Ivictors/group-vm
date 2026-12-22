package com.groupvm.inventory;

import com.groupvm.inventory.application.RegistrationConflictException;
import com.groupvm.inventory.application.IdempotencyConflictException;
import com.groupvm.inventory.application.StockService;
import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.domain.StockMovement;
import com.groupvm.inventory.infra.StockRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("integration")
@TestPropertySource(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://identity.example.test/realms/inventory",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:9/jwks",
        "inventory.catalog.base-url=http://127.0.0.1:9",
        "inventory.catalog.token-uri=http://127.0.0.1:9/token",
        "inventory.catalog.client-id=integration-test",
        "inventory.catalog.client-secret=integration-test-only",
        "inventory.catalog.allow-insecure-http=true"
})
class StockPersistenceIntegrationTest {
    @Autowired StockService stockService;
    @Autowired StockRepository stocks;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;

    @Test
    void registrationAndAdjustmentsAreAuditedAndReplaySafeAcrossDatabaseReads() {
        UUID id = UUID.randomUUID();
        assertTrue(stockService.register(id, 10, "admin-a").created());
        UUID key = UUID.randomUUID();
        Stock response = stockService.adjust(id, -3, "damage", "admin-a", key);
        assertEquals(7, response.onHand());
        assertEquals(7, stockService.adjust(id, -3, "damage", "admin-a", key).onHand());
        assertFalse(stockService.register(id, 10, "admin-a").created());
        assertEquals(7, stockService.register(id, 10, "admin-a").stock().onHand());
        assertThrows(RegistrationConflictException.class, () -> stockService.register(id, 9, "admin-a"));
        assertEquals(7, stocks.find(id).orElseThrow().onHand());
        assertEquals(2L, count("stock_movements", id));
        assertEquals(1L, count("adjustment_records", id));
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '1'", Long.class));
    }

    @Test
    void concurrentIdenticalRegistrationCreatesOneInitialMovement() throws Exception {
        UUID id = UUID.randomUUID();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> { start.await(); return stockService.register(id, 5, "admin-a"); });
            var second = workers.submit(() -> { start.await(); return stockService.register(id, 5, "admin-a"); });
            start.countDown();
            var a = first.get(15, TimeUnit.SECONDS);
            var b = second.get(15, TimeUnit.SECONDS);
            assertTrue(a.created() ^ b.created());
            assertEquals(5, a.stock().onHand());
            assertEquals(5, b.stock().onHand());
        }
        assertEquals(1L, count("stock_movements", id));
    }

    @Test
    void adjustmentCannotConsumeReservedStock() {
        UUID id = UUID.randomUUID();
        stockService.register(id, 5, "admin-a");
        jdbc.update("UPDATE inventory_stock SET reserved = 4 WHERE product_id = ?", id);
        assertThrows(IllegalArgumentException.class,
                () -> stockService.adjust(id, -2, "damage", "admin-a", UUID.randomUUID()));
        assertEquals(5, stocks.find(id).orElseThrow().onHand());
        assertEquals(4, stocks.find(id).orElseThrow().reserved());
        assertEquals(1L, count("stock_movements", id));
        assertEquals(0L, count("adjustment_records", id));
    }

    @Test
    void adjustmentKeyBindsPayloadAndReplaysRecordedSnapshot() {
        UUID id = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        stockService.register(id, 10, "admin-a");
        stockService.register(other, 10, "admin-a");
        Stock recorded = stockService.adjust(id, -2, "damage", "admin-a", key);
        stockService.adjust(id, 1, "restock", "admin-a", UUID.randomUUID());
        assertEquals(8, stockService.adjust(id, -2, "damage", "admin-a", key).onHand());
        assertEquals(recorded.version(), stockService.adjust(id, -2, "damage", "admin-a", key).version());
        assertThrows(IdempotencyConflictException.class,
                () -> stockService.adjust(id, -3, "damage", "admin-a", key));
        assertThrows(IdempotencyConflictException.class,
                () -> stockService.adjust(other, -2, "damage", "admin-a", key));
        assertEquals(9, stocks.find(id).orElseThrow().onHand());
        assertEquals(10, stocks.find(other).orElseThrow().onHand());
        assertEquals(3L, count("stock_movements", id));
        assertEquals(1L, count("stock_movements", other));
    }

    @Test
    void databaseRejectsInvalidQuantitiesAndDuplicateRegistration() {
        UUID id = UUID.randomUUID();
        stockService.register(id, 5, "admin-a");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE inventory_stock SET reserved = 6 WHERE product_id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "UPDATE inventory_stock SET on_hand = -1 WHERE product_id = ?", id));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO inventory_stock(product_id, initial_quantity, on_hand, reserved, version) VALUES (?, 1, 1, 0, 0)", id));
        assertEquals(5, stocks.find(id).orElseThrow().available());
    }

    @Test
    void movementsAreAppendOnlyAndReservationEventsRequireReference() {
        UUID id = UUID.randomUUID();
        stockService.register(id, 5, "admin-a");
        assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE stock_movements SET quantity = 4 WHERE product_id = ?", id));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("DELETE FROM stock_movements WHERE product_id = ?", id));
        assertThrows(DataAccessException.class,
                () -> jdbc.execute("TRUNCATE stock_movements"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO stock_movements(id, product_id, type, quantity, actor, occurred_at)
                VALUES (?, ?, 'RESERVE', 1, 'commerce-service', now())
                """, UUID.randomUUID(), id));
        assertEquals(1L, count("stock_movements", id));
    }

    @Test
    void concurrentReuseOfKeyAcrossProductsReturnsTypedConflict() throws Exception {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        stockService.register(firstId, 5, "admin-a");
        stockService.register(secondId, 5, "admin-a");
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> adjustWithSharedKey(start, firstId, key));
            var second = workers.submit(() -> adjustWithSharedKey(start, secondId, key));
            start.countDown();
            assertTrue(first.get(15, TimeUnit.SECONDS) ^ second.get(15, TimeUnit.SECONDS));
        }
        assertEquals(9L, stocks.find(firstId).orElseThrow().onHand()
                + stocks.find(secondId).orElseThrow().onHand());
        assertEquals(3L, count("stock_movements", firstId) + count("stock_movements", secondId));
    }

    private boolean adjustWithSharedKey(CountDownLatch start, UUID id, UUID key) throws InterruptedException {
        start.await();
        try {
            stockService.adjust(id, -1, "damage", "admin-a", key);
            return true;
        } catch (IdempotencyConflictException expected) {
            return false;
        }
    }

    @Test
    void rollbackRevertsStockMovementAndIdempotencyRecordTogether() {
        UUID id = UUID.randomUUID();
        stockService.register(id, 5, "admin-a");
        UUID key = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
            stockService.adjust(id, -2, "damage", "admin-a", key);
            throw new IllegalStateException("Force rollback after all three writes");
        }));
        assertEquals(5, stocks.find(id).orElseThrow().onHand());
        assertEquals(1L, count("stock_movements", id));
        assertEquals(0L, count("adjustment_records", id));
    }

    @Test
    void rejectedMovementInsertRollsBackStockUpdate() {
        UUID id = UUID.randomUUID();
        stockService.register(id, 5, "admin-a");
        assertThrows(DataIntegrityViolationException.class, () -> transactions.executeWithoutResult(status -> {
            Stock current = stocks.findForUpdate(id).orElseThrow();
            stocks.update(current.adjust(-1), current.version());
            jdbc.update("""
                    INSERT INTO stock_movements(id, product_id, type, quantity, actor, occurred_at)
                    VALUES (?, ?, 'ADJUSTMENT', 0, 'admin-a', now())
                    """, UUID.randomUUID(), id);
        }));
        assertEquals(5, stocks.find(id).orElseThrow().onHand());
        assertEquals(1L, count("stock_movements", id));
    }

    @Test
    void simultaneousAdjustmentsCannotMakeAvailableStockNegative() throws Exception {
        UUID id = UUID.randomUUID();
        stockService.register(id, 5, "admin-a");
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> adjustAfter(start, id));
            var second = workers.submit(() -> adjustAfter(start, id));
            start.countDown();
            assertTrue(first.get(15, TimeUnit.SECONDS) ^ second.get(15, TimeUnit.SECONDS));
        }
        assertEquals(1, stocks.find(id).orElseThrow().available());
        assertEquals(2L, count("stock_movements", id));
    }

    @Test
    void movementPagesHaveStableNewestFirstOrderAndTotal() {
        UUID id = UUID.randomUUID();
        stockService.register(id, 5, "admin-a");
        Instant later = Instant.now().plusSeconds(60);
        stocks.insertMovement(StockMovement.adjustment(id, 1, "count-a", "admin-a", later));
        stocks.insertMovement(StockMovement.adjustment(id, -1, "count-b", "admin-a", later.plusSeconds(1)));
        assertEquals(3L, stocks.movementCount(id));
        assertEquals("count-b", stocks.movements(id, 0, 1).get(0).reason());
        assertEquals("count-a", stocks.movements(id, 1, 1).get(0).reason());
        assertEquals(0, stocks.movements(id, 3, 1).size());
    }

    private boolean adjustAfter(CountDownLatch start, UUID id) throws InterruptedException {
        start.await();
        try {
            stockService.adjust(id, -4, "sale correction", "admin-a", UUID.randomUUID());
            return true;
        } catch (IllegalArgumentException expected) {
            return false;
        }
    }

    private long count(String table, UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE product_id = ?", Long.class, id);
    }

}
