package com.groupvm.catalog.resource.dto;

import com.groupvm.catalog.domain.Product;
import com.groupvm.catalog.domain.ProductStatus;

import java.util.UUID;

public record InventoryProductResponse(UUID productId, ProductStatus status) {
    public static InventoryProductResponse from(Product product) {
        return new InventoryProductResponse(product.getId(), product.getStatus());
    }
}
