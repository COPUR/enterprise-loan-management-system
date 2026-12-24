package com.bank.loan.infrastructure.web;

import com.bank.loan.application.LoanNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Production exception handler scoped to {@link LoanController}, aligning runtime HTTP responses
 * (400/404/422) with {@code api/openapi/loan-context.yaml} ErrorResponse.
 */
@RestControllerAdvice(assignableTypes = LoanController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LoanControllerExceptionHandler {

    private static final Pattern SAFE_INTERACTION_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    @ExceptionHandler(LoanNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(LoanNotFoundException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ErrorResponse.of("NOT_FOUND", ex.getMessage(), request));
    }

    @ExceptionHandler({
        HandlerMethodValidationException.class,
        MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentNotValidException.class,
        ConstraintViolationException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(ErrorResponse.of("INVALID_REQUEST", sanitizedBadRequestMessage(ex), request));
    }

    @ExceptionHandler({IllegalStateException.class, IllegalArgumentException.class})
    public ResponseEntity<ErrorResponse> handleBusinessRuleViolation(RuntimeException ex, HttpServletRequest request) {
        if (ex.getMessage() != null && ex.getMessage().contains("cannot be null or empty")) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("INVALID_REQUEST", "Invalid loan identifier", request));
        }
        return ResponseEntity.status(422)
            .body(ErrorResponse.of("BUSINESS_RULE_VIOLATION", ex.getMessage(), request));
    }

    private static String sanitizedBadRequestMessage(Exception ex) {
        if (ex instanceof MethodArgumentNotValidException validEx
                && !validEx.getBindingResult().getFieldErrors().isEmpty()) {
            String msg = validEx.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
            return msg != null ? msg : "Validation failed for request payload";
        }
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            return "Invalid parameter value for '" + mismatch.getName() + "'";
        }
        if (ex instanceof HandlerMethodValidationException || ex instanceof ConstraintViolationException) {
            return "Validation failed for request parameters";
        }
        return "Malformed or unreadable JSON request payload";
    }

    public record ErrorResponse(String code, String message, String interactionId, Instant timestamp) {
        static ErrorResponse of(String code, String message, HttpServletRequest request) {
            String headerId = request != null ? request.getHeader("X-FAPI-Interaction-ID") : null;
            String interactionId = headerId != null && SAFE_INTERACTION_ID.matcher(headerId).matches()
                ? headerId
                : UUID.randomUUID().toString();
            return new ErrorResponse(
                code,
                message != null ? message : code,
                interactionId,
                Instant.now()
            );
        }
    }
}
