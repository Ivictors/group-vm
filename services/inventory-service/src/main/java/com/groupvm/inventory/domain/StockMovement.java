package com.groupvm.inventory.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record StockMovement(UUID id, UUID productId, Type type, long quantity,
                            String actor, String reason, UUID reservationId, Instant occurredAt) {
    public enum Type { INITIAL, ADJUSTMENT, RESERVE, RELEASE, EXPIRE, CONSUME }

    public StockMovement {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (actor == null || actor.isBlank()) throw new IllegalArgumentException("Movement actor is required");
        if (type == Type.INITIAL && quantity < 0) throw new IllegalArgumentException("Initial quantity cannot be negative");
        if (type == Type.ADJUSTMENT && (quantity == 0 || reason == null || reason.isBlank() || reason.length() > 500)) {
            throw new IllegalArgumentException("Adjustment needs a nonzero delta and reason");
        }
        if (type != Type.INITIAL && type != Type.ADJUSTMENT && quantity <= 0) {
            throw new IllegalArgumentException("Movement quantity must be positive");
        }
        if ((type == Type.INITIAL || type == Type.ADJUSTMENT) && reservationId != null) {
            throw new IllegalArgumentException("Registration and adjustment cannot reference a reservation");
        }
        if (type != Type.INITIAL && type != Type.ADJUSTMENT && reservationId == null) {
            throw new IllegalArgumentException("Reservation movement requires reservation ID");
        }
    }

    public static StockMovement initial(UUID productId, long quantity, String actor, Instant at) {
        return new StockMovement(UUID.randomUUID(), productId, Type.INITIAL, quantity, actor, null, null, at);
    }

    public static StockMovement adjustment(UUID productId, long delta, String reason, String actor, Instant at) {
        return new StockMovement(UUID.randomUUID(), productId, Type.ADJUSTMENT, delta, actor, reason, null, at);
    }
}
