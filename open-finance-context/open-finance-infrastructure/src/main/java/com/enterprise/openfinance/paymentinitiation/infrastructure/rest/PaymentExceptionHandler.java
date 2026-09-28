package com.enterprise.openfinance.paymentinitiation.infrastructure.rest;

import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.infrastructure.rest.dto.PaymentErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.enterprise.openfinance.paymentinitiation.infrastructure.rest")
public class PaymentExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<PaymentErrorResponse> handleBadRequest(IllegalArgumentException exception,
                                                                 HttpServletRequest request) {
        return ResponseEntity.badRequest()
                .body(PaymentErrorResponse.of("INVALID_REQUEST", exception.getMessage(), interactionId(request)));
    }

    /** The key is bound to another request or payment (XD-11): a deterministic 409, never a 500. */
    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<PaymentErrorResponse> handleIdempotencyConflict(IdempotencyConflictException exception,
                                                                          HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(PaymentErrorResponse.of("CONFLICT", exception.getMessage(), interactionId(request)));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<PaymentErrorResponse> handleIllegalState(IllegalStateException exception,
                                                                   HttpServletRequest request) {
        if ("Insufficient funds".equals(exception.getMessage())
                || "Consent binding validation failed".equals(exception.getMessage())) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                    .body(PaymentErrorResponse.of("BUSINESS_RULE_VIOLATION", exception.getMessage(), interactionId(request)));
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(PaymentErrorResponse.of("CONFLICT", exception.getMessage(), interactionId(request)));
    }

    /** Nothing was persisted, so the TPP may retry with the same idempotency key. */
    @ExceptionHandler(FundsReservationUnavailableException.class)
    public ResponseEntity<PaymentErrorResponse> handleFundsReservationUnavailable(
            FundsReservationUnavailableException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(PaymentErrorResponse.of(
                        "SERVICE_UNAVAILABLE",
                        "Funds reservation is temporarily unavailable",
                        interactionId(request)
                ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<PaymentErrorResponse> handleUnexpected(Exception exception,
                                                                 HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(PaymentErrorResponse.of("INTERNAL_ERROR", "Unexpected error occurred", interactionId(request)));
    }

    private static String interactionId(HttpServletRequest request) {
        return request.getHeader("X-FAPI-Interaction-ID");
    }
}
