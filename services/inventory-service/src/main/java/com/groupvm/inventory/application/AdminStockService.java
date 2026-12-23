package com.groupvm.inventory.application;

import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.domain.StockMovement;
import com.groupvm.inventory.infra.StockRepository;
import com.groupvm.inventory.infra.CatalogProductClient;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.List;

@Service
public class AdminStockService {
    public static final int MAX_MOVEMENT_PAGE = 1000;
    private final StockService stock;
    private final StockRepository repository;
    private final CatalogProductClient catalog;

    public AdminStockService(StockService stock, StockRepository repository, CatalogProductClient catalog) {
        this.stock = stock;
        this.repository = repository;
        this.catalog = catalog;
    }

    public StockService.RegistrationResult register(UUID productId, long quantity, String actor) {
        var existing = repository.find(productId);
        if (existing.isPresent()) {
            if (existing.get().initialQuantity() != quantity) throw new RegistrationConflictException();
            return new StockService.RegistrationResult(existing.get(), false);
        }
        catalog.verifyRegistrable(productId);
        return stock.register(productId, quantity, actor);
    }

    public Stock get(UUID productId) {
        return repository.find(productId).orElseThrow(() -> new StockNotFoundException(productId));
    }

    public Stock adjust(UUID productId, long delta, String reason, String actor, UUID key) {
        return stock.adjust(productId, delta, reason, actor, key);
    }

    public MovementPage movements(UUID productId, int page, int size) {
        if (page < 0 || page > MAX_MOVEMENT_PAGE || size < 1 || size > 100)
            throw new IllegalArgumentException("Invalid page or size");
        get(productId);
        return new MovementPage(repository.movements(productId, page, size), page, size,
                repository.movementCount(productId));
    }

    public record MovementPage(List<StockMovement> items, int page, int size, long totalElements) { }
}
