package com.bank.loan.infrastructure.web;

import com.bank.loan.application.CheckoutFeatureDisabledException;
import com.bank.loan.application.InsufficientCreditException;
import com.bank.loan.application.LoanNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.UUID;

/**
 * Production exception handler scoped to {@link LoanController}, aligning runtime HTTP responses
 * (400/404/422) with {@code api/openapi/loan-context.yaml} ErrorResponse.
 */
@RestControllerAdvice(assignableTypes = LoanController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LoanControllerExceptionHandler {

    @ExceptionHandler(LoanNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(LoanNotFoundException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ErrorResponse.of("NOT_FOUND", ex.getMessage(), request));
    }

    @ExceptionHandler({
        MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentNotValidException.class,
        ConstraintViolationException.class,
        MissingRequestHeaderException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(ErrorResponse.of("INVALID_REQUEST", "Invalid request input: " + safeMessage(ex), request));
    }

    @ExceptionHandler(CheckoutFeatureDisabledException.class)
    public ResponseEntity<ErrorResponse> handleFeatureDisabled(
            CheckoutFeatureDisabledException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(ErrorResponse.of("FEATURE_DISABLED", ex.getMessage(), request));
    }

    @ExceptionHandler({
        IllegalStateException.class,
        IllegalArgumentException.class,
        InsufficientCreditException.class
    })
    public ResponseEntity<ErrorResponse> handleBusinessRuleViolation(RuntimeException ex, HttpServletRequest request) {
        return ResponseEntity.status(422)
            .body(ErrorResponse.of("BUSINESS_RULE_VIOLATION", ex.getMessage(), request));
    }

    private static String safeMessage(Exception ex) {
        return ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
    }

    public record ErrorResponse(String code, String message, String interactionId, Instant timestamp) {
        static ErrorResponse of(String code, String message, HttpServletRequest request) {
            String interactionId = request != null ? request.getHeader("X-FAPI-Interaction-ID") : null;
            if (interactionId == null || interactionId.isBlank()) {
                interactionId = UUID.randomUUID().toString();
            }
            return new ErrorResponse(
                code,
                message != null ? message : code,
                interactionId,
                Instant.now()
            );
        }
    }
}
