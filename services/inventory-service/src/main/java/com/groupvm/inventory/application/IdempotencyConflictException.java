package com.groupvm.inventory.application;

public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException() { super("Idempotency key belongs to another adjustment"); }
}
