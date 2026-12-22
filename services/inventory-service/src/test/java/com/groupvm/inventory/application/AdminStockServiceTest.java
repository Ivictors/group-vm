package com.groupvm.inventory.application;

import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.infra.CatalogProductClient;
import com.groupvm.inventory.infra.StockRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AdminStockServiceTest {
    private final StockService stock = mock(StockService.class);
    private final StockRepository repository = mock(StockRepository.class);
    private final CatalogProductClient catalog = mock(CatalogProductClient.class);
    private final AdminStockService service = new AdminStockService(stock, repository, catalog);
    private final UUID productId = UUID.randomUUID();

    @Test
    void exactReplayReturnsExistingStockWithoutCatalogOrWrite() {
        var existing = Stock.register(productId, 5);
        when(repository.find(productId)).thenReturn(Optional.of(existing));
        var result = service.register(productId, 5, "admin-1");
        assertFalse(result.created());
        assertEquals(existing, result.stock());
        verifyNoInteractions(catalog, stock);
    }

    @Test
    void changedInitialQuantityConflictsWithoutCatalogOrWrite() {
        when(repository.find(productId)).thenReturn(Optional.of(Stock.register(productId, 5)));
        assertThrows(RegistrationConflictException.class, () -> service.register(productId, 6, "admin-1"));
        verifyNoInteractions(catalog, stock);
    }

    @Test
    void firstRegistrationVerifiesCatalogBeforeStockWrite() {
        when(repository.find(productId)).thenReturn(Optional.empty());
        var expected = new StockService.RegistrationResult(Stock.register(productId, 5), true);
        when(stock.register(productId, 5, "admin-1")).thenReturn(expected);
        assertEquals(expected, service.register(productId, 5, "admin-1"));
        var order = inOrder(catalog, stock);
        order.verify(catalog).verifyRegistrable(productId);
        order.verify(stock).register(productId, 5, "admin-1");
    }

    @Test
    void catalogFailuresNeverWriteStock() {
        when(repository.find(productId)).thenReturn(Optional.empty());
        for (RuntimeException failure : new RuntimeException[]{new CatalogProductNotFoundException(),
                new CatalogProductArchivedException(), new CatalogUnavailableException()}) {
            doThrow(failure).when(catalog).verifyRegistrable(productId);
            assertThrows(failure.getClass(), () -> service.register(productId, 5, "admin-1"));
            verifyNoInteractions(stock);
        }
    }

    @Test
    void rejectsExcessiveMovementPageBeforeQueryingStock() {
        assertThrows(IllegalArgumentException.class, () -> service.movements(productId, 1001, 100));
        verifyNoInteractions(repository);
    }
}
