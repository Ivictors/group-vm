package com.groupvm.inventory.resource;

import com.groupvm.inventory.domain.InsufficientUnreservedStockException;
import com.groupvm.inventory.application.CatalogProductArchivedException;
import com.groupvm.inventory.application.CatalogProductNotFoundException;
import com.groupvm.inventory.application.CatalogUnavailableException;
import com.groupvm.inventory.application.IdempotencyConflictException;
import com.groupvm.inventory.application.RegistrationConflictException;
import com.groupvm.inventory.application.StockNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingRequestHeaderException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(StockNotFoundException.class)
    ResponseEntity<ProblemDetail> stockNotFound(StockNotFoundException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "stock_not_found", request);
    }

    @ExceptionHandler(CatalogProductNotFoundException.class)
    ResponseEntity<ProblemDetail> productNotFound(CatalogProductNotFoundException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "product_not_found", request);
    }

    @ExceptionHandler(CatalogProductArchivedException.class)
    ResponseEntity<ProblemDetail> archived(CatalogProductArchivedException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "product_archived", request);
    }

    @ExceptionHandler(RegistrationConflictException.class)
    ResponseEntity<ProblemDetail> duplicate(RegistrationConflictException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "duplicate_registration", request);
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<ProblemDetail> idempotency(IdempotencyConflictException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "idempotency_conflict", request);
    }

    @ExceptionHandler(CatalogUnavailableException.class)
    ResponseEntity<ProblemDetail> unavailable(CatalogUnavailableException exception, HttpServletRequest request) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "dependency_unavailable", request);
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, HttpServletRequest request) {
        var problem = ProblemDetail.forStatus(status);
        problem.setProperty("code", code);
        problem.setProperty("correlationId", RequestCorrelationFilter.id(request));
        return ResponseEntity.status(status).body(problem);
    }

    @ExceptionHandler(InsufficientUnreservedStockException.class)
    ResponseEntity<ProblemDetail> insufficient(InsufficientUnreservedStockException exception, HttpServletRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
        problem.setProperty("code", "insufficient_unreserved_stock");
        problem.setProperty("correlationId", RequestCorrelationFilter.id(request));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class, MissingRequestHeaderException.class,
            IllegalArgumentException.class})
    ResponseEntity<ProblemDetail> badRequest(Exception exception, HttpServletRequest request) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request");
        problem.setProperty("correlationId", RequestCorrelationFilter.id(request));
        return ResponseEntity.badRequest().body(problem);
    }
}
