package com.groupvm.inventory.application;

import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.domain.StockMovement;
import com.groupvm.inventory.infra.StockRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

@Service
public class StockService {
    private final StockRepository repository;
    private final Clock clock;
    private final Duration adjustmentKeyRetention;

    public StockService(StockRepository repository, Clock clock,
                        @Value("${inventory.adjustment-key-retention-hours:24}") long retentionHours) {
        if (retentionHours < 1) throw new IllegalArgumentException("Adjustment retention must be positive");
        this.repository = repository;
        this.clock = clock;
        this.adjustmentKeyRetention = Duration.ofHours(retentionHours);
    }

    @Transactional
    public RegistrationResult register(UUID productId, long initialQuantity, String actor) {
        validateActor(actor);
        Stock initial = Stock.register(productId, initialQuantity);
        if (repository.insertStockIfAbsent(initial)) {
            repository.insertMovement(StockMovement.initial(productId, initialQuantity, actor, clock.instant()));
            return new RegistrationResult(initial, true);
        }
        Stock existing = repository.find(productId).orElseThrow(() -> new StockNotFoundException(productId));
        if (existing.initialQuantity() != initialQuantity) throw new RegistrationConflictException();
        return new RegistrationResult(existing, false);
    }

    @Transactional
    public Stock adjust(UUID productId, long delta, String reason, String actor, UUID key) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(key, "key");
        validateActor(actor);
        if (reason == null || reason.isBlank() || reason.length() > 500) {
            throw new IllegalArgumentException("Adjustment reason is required and limited to 500 characters");
        }
        repository.lockAdjustmentKey(key, actor);
        var prior = repository.findAdjustment(key, actor);
        if (prior.isPresent()) {
            AdjustmentRecord record = prior.get();
            if (clock.instant().isBefore(record.expiresAt())) {
                if (!record.matches(productId, delta, reason)) throw new IdempotencyConflictException();
                return record.result();
            }
            repository.deleteAdjustment(key, actor);
        }
        Stock current = repository.findForUpdate(productId).orElseThrow(() -> new StockNotFoundException(productId));
        Stock updated = current.adjust(delta);
        repository.update(updated, current.version());
        repository.insertMovement(StockMovement.adjustment(productId, delta, reason, actor, clock.instant()));
        repository.insertAdjustment(new AdjustmentRecord(key, actor, productId, delta, reason,
                updated, clock.instant().plus(adjustmentKeyRetention)));
        return updated;
    }

    private static void validateActor(String actor) {
        if (actor == null || actor.isBlank()) throw new IllegalArgumentException("Validated actor is required");
    }

    public record RegistrationResult(Stock stock, boolean created) { }
}
