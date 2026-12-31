package com.bank.payment.infrastructure.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;

/**
 * Uniform FAPI-compliant error response handling for payment REST endpoints.
 */
@RestControllerAdvice(assignableTypes = PaymentController.class)
public class PaymentApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(PaymentApiExceptionHandler.class);
    public static final String INTERACTION_ID_HEADER = "X-FAPI-Interaction-ID";

    public record PaymentErrorResponse(
            String code,
            String message,
            String interactionId,
            Instant timestamp
    ) {
        public static PaymentErrorResponse of(String code, String message, String interactionId) {
            String normalizedInteractionId = (interactionId == null || interactionId.isBlank())
                    ? "missing"
                    : interactionId;
            return new PaymentErrorResponse(code, message, normalizedInteractionId, Instant.now());
        }
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<PaymentErrorResponse> handleValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .orElse("Request validation failed");
        return ResponseEntity.badRequest().body(
                PaymentErrorResponse.of("INVALID_REQUEST", detail, request.getHeader(INTERACTION_ID_HEADER))
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<PaymentErrorResponse> handleBadRequest(
            IllegalArgumentException ex,
            HttpServletRequest request
    ) {
        return ResponseEntity.badRequest().body(
                PaymentErrorResponse.of("INVALID_REQUEST", ex.getMessage(), request.getHeader(INTERACTION_ID_HEADER))
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<PaymentErrorResponse> handleAccessDenied(
            AccessDeniedException ex,
            HttpServletRequest request
    ) {
        String interactionId = request.getHeader(INTERACTION_ID_HEADER);
        log.warn(
                "Payment access denied interactionId={} exceptionType={}",
                sanitizeForLog(interactionId),
                ex.getClass().getSimpleName()
        );
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
                PaymentErrorResponse.of("FORBIDDEN", "Access denied", interactionId)
        );
    }

    private static String sanitizeForLog(String value) {
        if (value == null || value.isBlank()) {
            return "missing";
        }
        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    static void writeError(
            HttpServletRequest request,
            HttpServletResponse response,
            ObjectMapper objectMapper,
            int status,
            String code,
            String message
    ) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        PaymentErrorResponse error = PaymentErrorResponse.of(
                code,
                message,
                request.getHeader(INTERACTION_ID_HEADER)
        );
        response.getWriter().write(objectMapper.writeValueAsString(error));
    }
}
