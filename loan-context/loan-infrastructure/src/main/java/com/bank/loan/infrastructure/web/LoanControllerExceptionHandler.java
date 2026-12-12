package com.bank.loan.infrastructure.web;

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
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * REST exception handler scoped to {@link LoanController}.
 */
@RestControllerAdvice(assignableTypes = LoanController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LoanControllerExceptionHandler {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final Pattern SAFE_INTERACTION_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    public record ErrorResponse(String code, String message, String interactionId, Instant timestamp) {}

    @ExceptionHandler(LoanNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleLoanNotFound(
            LoanNotFoundException ex,
            HttpServletRequest request) {
        return buildError(HttpStatus.NOT_FOUND, "LOAN_NOT_FOUND", ex.getMessage(), interactionId(request));
    }

    @ExceptionHandler({InsufficientCreditException.class, IllegalStateException.class})
    public ResponseEntity<ErrorResponse> handleBusinessRuleViolation(
            RuntimeException ex,
            HttpServletRequest request) {
        String code = ex instanceof InsufficientCreditException ? "INSUFFICIENT_CREDIT" : "BUSINESS_RULE_VIOLATION";
        return buildError(HttpStatus.UNPROCESSABLE_CONTENT, code, ex.getMessage(), interactionId(request));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleBeanValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
            .map(err -> err.getField() + ": " + err.getDefaultMessage())
            .distinct()
            .collect(Collectors.joining("; "));
        if (message.isBlank()) {
            message = "Invalid request parameters";
        }
        return buildError(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message, interactionId(request));
    }

    @ExceptionHandler({
        ConstraintViolationException.class,
        HandlerMethodValidationException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class,
        IllegalArgumentException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(
            Exception ex,
            HttpServletRequest request) {
        String message = ex instanceof IllegalArgumentException && ex.getMessage() != null
            ? ex.getMessage()
            : "Invalid request parameters";
        return buildError(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message, interactionId(request));
    }

    private static String interactionId(HttpServletRequest request) {
        return request == null ? null : request.getHeader(INTERACTION_HEADER);
    }

    private static ResponseEntity<ErrorResponse> buildError(
            HttpStatus status,
            String code,
            String message,
            String interactionId) {
        String safeInteractionId = interactionId != null && SAFE_INTERACTION_ID.matcher(interactionId).matches()
            ? interactionId
            : "unknown";
        String safeMessage = message == null || message.isBlank() ? status.getReasonPhrase() : message;
        return ResponseEntity.status(status).body(new ErrorResponse(code, safeMessage, safeInteractionId, Instant.now()));
    }
}
