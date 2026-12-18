package com.groupvm.inventory.application;

import com.groupvm.inventory.domain.Stock;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AdjustmentRecord(UUID key, String actor, UUID productId, long delta, String reason,
                               Stock result, Instant expiresAt) {
    public AdjustmentRecord {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (actor == null || actor.isBlank() || reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Actor and reason are required");
        }
    }

    public boolean matches(UUID productId, long delta, String reason) {
        return this.productId.equals(productId) && this.delta == delta && this.reason.equals(reason);
    }
}
