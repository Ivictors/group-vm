package com.groupvm.inventory.application;

import java.util.UUID;

public class StockNotFoundException extends RuntimeException {
    public StockNotFoundException(UUID productId) { super("Stock not registered for " + productId); }
}
