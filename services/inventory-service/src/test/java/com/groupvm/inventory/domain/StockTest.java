package com.groupvm.inventory.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StockTest {
    private final UUID productId = UUID.randomUUID();

    @Test
    void registrationRejectsNegativeInitialQuantity() {
        assertThrows(IllegalArgumentException.class, () -> Stock.register(productId, -1));
    }

    @Test
    void adjustmentCannotConsumeReservedUnitsOrOverflow() {
        Stock stock = new Stock(productId, 10, 8, 5, 0);
        assertThrows(IllegalArgumentException.class, () -> stock.adjust(-4));
        assertEquals(8, stock.onHand());
        assertThrows(ArithmeticException.class, () -> new Stock(productId, 10, Long.MAX_VALUE, 0, 0).adjust(1));
    }

    @Test
    void signedAdjustmentKeepsInitialQuantityAndReservedStock() {
        Stock stock = new Stock(productId, 10, 8, 5, 0).adjust(-3);
        assertEquals(10, stock.initialQuantity());
        assertEquals(5, stock.onHand());
        assertEquals(5, stock.reserved());
        assertEquals(0, stock.available());
        assertEquals(1, stock.version());
    }

    @Test
    void rejectsInvalidPersistedStates() {
        assertThrows(IllegalArgumentException.class, () -> new Stock(productId, 0, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new Stock(productId, -1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Stock(productId, 0, 0, 0, -1));
    }

    @Test
    void movementRequiresActorAndValidTypeSpecificQuantity() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        assertThrows(IllegalArgumentException.class,
                () -> StockMovement.initial(productId, -1, "admin-a", now));
        assertThrows(IllegalArgumentException.class,
                () -> StockMovement.initial(productId, 1, " ", now));
        assertThrows(IllegalArgumentException.class,
                () -> StockMovement.adjustment(productId, 0, "damage", "admin-a", now));
        assertThrows(IllegalArgumentException.class,
                () -> StockMovement.adjustment(productId, -1, " ", "admin-a", now));
        assertEquals(-1, StockMovement.adjustment(productId, -1, "damage", "admin-a", now).quantity());
        assertThrows(IllegalArgumentException.class,
                () -> new StockMovement(UUID.randomUUID(), productId, StockMovement.Type.RESERVE,
                        1, "commerce-service", null, null, now));
        assertThrows(IllegalArgumentException.class,
                () -> new StockMovement(UUID.randomUUID(), productId, StockMovement.Type.INITIAL,
                        1, "admin-a", null, UUID.randomUUID(), now));
    }
}
