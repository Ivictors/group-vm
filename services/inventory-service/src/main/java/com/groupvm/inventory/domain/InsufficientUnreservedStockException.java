package com.groupvm.inventory.domain;

public class InsufficientUnreservedStockException extends IllegalArgumentException {
    public InsufficientUnreservedStockException() {
        super("Adjustment would consume reserved stock or make on-hand negative");
    }
}
