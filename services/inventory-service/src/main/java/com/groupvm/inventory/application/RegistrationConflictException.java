package com.groupvm.inventory.application;

public class RegistrationConflictException extends RuntimeException {
    public RegistrationConflictException() { super("Product already registered with different initial quantity"); }
}
