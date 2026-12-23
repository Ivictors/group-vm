package com.groupvm.inventory.application;

public class CatalogUnavailableException extends RuntimeException {
    public CatalogUnavailableException() { super("Catalog product status could not be verified"); }
    public CatalogUnavailableException(Throwable cause) { super("Catalog product status could not be verified", cause); }
}
