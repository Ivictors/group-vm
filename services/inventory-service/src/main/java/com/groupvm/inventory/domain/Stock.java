package com.groupvm.inventory.domain;

import java.util.Objects;
import java.util.UUID;

public record Stock(UUID productId, long initialQuantity, long onHand, long reserved, long version) {
    public Stock {
        Objects.requireNonNull(productId, "productId");
        if (initialQuantity < 0 || onHand < 0 || reserved < 0 || reserved > onHand || version < 0) {
            throw new IllegalArgumentException("Invalid stock quantities or version");
        }
    }

    public static Stock register(UUID productId, long initialQuantity) {
        return new Stock(productId, initialQuantity, initialQuantity, 0, 0);
    }

    public long available() {
        return onHand - reserved;
    }

    public Stock adjust(long delta) {
        if (delta == 0) throw new IllegalArgumentException("Adjustment delta must not be zero");
        long updated = Math.addExact(onHand, delta);
        if (updated < reserved) throw new IllegalArgumentException("Adjustment would consume reserved stock");
        return new Stock(productId, initialQuantity, updated, reserved, Math.addExact(version, 1));
    }
}
