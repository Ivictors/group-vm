package com.groupvm.catalog.resource;

import com.groupvm.catalog.application.ProductService;
import com.groupvm.catalog.resource.dto.InventoryProductResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/internal/products")
public class InternalProductResource {
    private final ProductService products;

    public InternalProductResource(ProductService products) {
        this.products = products;
    }

    @GetMapping("/{productId}")
    public InventoryProductResponse get(@PathVariable UUID productId) {
        return InventoryProductResponse.from(products.get(productId));
    }
}
