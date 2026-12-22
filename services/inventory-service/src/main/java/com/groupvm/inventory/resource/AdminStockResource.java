package com.groupvm.inventory.resource;

import com.groupvm.inventory.application.AdminStockService;
import com.groupvm.inventory.domain.Stock;
import com.groupvm.inventory.domain.StockMovement;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.List;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/admin/stock")
public class AdminStockResource {
    private final AdminStockService service;

    public AdminStockResource(AdminStockService service) { this.service = service; }

    @PutMapping("/{productId}")
    public ResponseEntity<StockResponse> register(@PathVariable UUID productId,
            @Valid @RequestBody InitialStockRequest request, JwtAuthenticationToken authentication) {
        var result = service.register(productId, request.quantity(), authentication.getName());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(StockResponse.from(result.stock()));
    }

    @GetMapping("/{productId}")
    public StockResponse get(@PathVariable UUID productId) {
        return StockResponse.from(service.get(productId));
    }

    @PostMapping("/{productId}/adjustments")
    public StockResponse adjust(@PathVariable UUID productId, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody AdjustmentRequest request, JwtAuthenticationToken authentication) {
        if (request.delta() == 0) throw new IllegalArgumentException("Adjustment delta must be nonzero");
        return StockResponse.from(service.adjust(productId, request.delta(), request.reason(), authentication.getName(), key));
    }

    @GetMapping("/{productId}/movements")
    public MovementPageResponse movements(@PathVariable UUID productId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || page > AdminStockService.MAX_MOVEMENT_PAGE || size < 1 || size > 100)
            throw new IllegalArgumentException("Invalid page or size");
        var result = service.movements(productId, page, size);
        return new MovementPageResponse(result.items().stream().map(MovementResponse::from).toList(),
                result.page(), result.size(), result.totalElements());
    }

    public record InitialStockRequest(@NotNull @Min(0) Long quantity) { }
    public record AdjustmentRequest(@NotNull Long delta, @NotBlank @Size(max = 500) String reason) { }
    public record StockResponse(UUID productId, long onHand, long reserved, long available) {
        static StockResponse from(Stock stock) {
            return new StockResponse(stock.productId(), stock.onHand(), stock.reserved(), stock.available());
        }
    }
    public record MovementPageResponse(List<MovementResponse> items, int page, int size, long totalElements) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MovementResponse(UUID id, UUID productId, StockMovement.Type type, long quantity,
                                   String actor, String reason, UUID reservationId, Instant occurredAt) {
        static MovementResponse from(StockMovement movement) {
            return new MovementResponse(movement.id(), movement.productId(), movement.type(), movement.quantity(),
                    movement.actor(), movement.reason(), movement.reservationId(), movement.occurredAt());
        }
    }
}
