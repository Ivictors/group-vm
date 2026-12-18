package com.groupvm.inventory.application;

import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.domain.StockMovement;
import com.groupvm.inventory.infra.StockRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StockServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-16T12:00:00Z");
    private final StockRepository repository = mock(StockRepository.class);
    private final StockService service = new StockService(repository, Clock.fixed(NOW, ZoneOffset.UTC), 24);
    private final UUID productId = UUID.randomUUID();

    @Test
    void registersOnceAndAuditsTheInitialQuantity() {
        when(repository.insertStockIfAbsent(any())).thenReturn(true);
        var result = service.register(productId, 8, "admin-subject");
        assertTrue(result.created());
        assertEquals(8, result.stock().initialQuantity());
        verify(repository).insertMovement(any(StockMovement.class));
    }

    @Test
    void exactRegistrationReplayReturnsCurrentStockWithoutAnotherMovement() {
        Stock changed = new Stock(productId, 8, 5, 2, 1);
        when(repository.find(productId)).thenReturn(Optional.of(changed));
        var result = service.register(productId, 8, "admin-subject");
        assertFalse(result.created());
        assertEquals(changed, result.stock());
        verify(repository, never()).insertMovement(any());
        assertThrows(RegistrationConflictException.class,
                () -> service.register(productId, 9, "admin-subject"));
    }

    @Test
    void adjustmentReplayReturnsRecordedSnapshotWithoutASecondWrite() {
        UUID key = UUID.randomUUID();
        Stock current = new Stock(productId, 8, 8, 0, 0);
        Stock recorded = current.adjust(-2);
        var record = new AdjustmentRecord(key, "admin-subject", productId, -2, "damage",
                recorded, NOW.plusSeconds(24 * 3600));
        when(repository.findForUpdate(productId)).thenReturn(Optional.of(current));
        when(repository.findAdjustment(key, "admin-subject")).thenReturn(Optional.of(record));
        assertEquals(recorded, service.adjust(productId, -2, "damage", "admin-subject", key));
        verify(repository, never()).update(any(), anyLong());
        verify(repository, never()).insertMovement(any());
        assertThrows(IdempotencyConflictException.class,
                () -> service.adjust(productId, -3, "damage", "admin-subject", key));
    }

    @Test
    void reusedKeyForUnknownProductIsAConflictBeforeStockLookup() {
        UUID key = UUID.randomUUID();
        Stock recorded = Stock.register(productId, 8).adjust(-1);
        when(repository.findAdjustment(key, "admin-subject"))
                .thenReturn(Optional.of(new AdjustmentRecord(key, "admin-subject", productId,
                        -1, "damage", recorded, NOW.plusSeconds(60))));
        UUID unknownProduct = UUID.randomUUID();
        assertThrows(IdempotencyConflictException.class,
                () -> service.adjust(unknownProduct, -1, "damage", "admin-subject", key));
        verify(repository, never()).findForUpdate(unknownProduct);
    }

    @Test
    void adjustmentBelowReservedIsRejectedBeforePersistence() {
        when(repository.findForUpdate(productId))
                .thenReturn(Optional.of(new Stock(productId, 8, 8, 6, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> service.adjust(productId, -3, "damage", "admin-subject", UUID.randomUUID()));
        verify(repository, never()).update(any(), anyLong());
    }

    @Test
    void expiredKeyMayBeReusedAtTheBoundary() {
        UUID key = UUID.randomUUID();
        Stock current = new Stock(productId, 8, 8, 0, 0);
        Stock previous = current.adjust(-1);
        when(repository.findForUpdate(productId)).thenReturn(Optional.of(current));
        when(repository.findAdjustment(key, "admin-subject"))
                .thenReturn(Optional.of(new AdjustmentRecord(key, "admin-subject", productId,
                        -1, "old", previous, NOW)));
        assertEquals(current.adjust(1), service.adjust(productId, 1, "new", "admin-subject", key));
        verify(repository).deleteAdjustment(key, "admin-subject");
        verify(repository).insertMovement(any(StockMovement.class));
    }
}
