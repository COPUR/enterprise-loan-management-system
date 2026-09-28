package com.enterprise.openfinance.consentauthorization.infrastructure.rest;

import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;
import com.enterprise.openfinance.consentauthorization.infrastructure.observability.EventContextKeys;
import com.enterprise.openfinance.consentauthorization.infrastructure.observability.OpenFinanceEventContextFilter;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.exception.InternalAuthenticationException;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.exception.InternalTokenUnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Locale;
import java.util.Set;

/**
 * Error contract for the consent and internal APIs: a machine-readable code, a message that never carries database
 * or framework detail, and the request's interaction id. Input Spring rejects before a use case runs (missing
 * header, unreadable body, constraint violation, unknown path, wrong method or media type) keeps its 4xx status
 * instead of becoming a 500 (TC-SEC-002, TC-AUD-004). The embedded authorization server's endpoints answer in the
 * OAuth error format through {@link OAuthExceptionHandler}.
 */
@RestControllerAdvice
public class ConsentExceptionHandler {

    static final String INVALID_REQUEST_MESSAGE = "Request is invalid";

    /**
     * PostgreSQL names of the outbox primary key and idempotency-key constraints: a violation means another
     * transaction already recorded the same deterministic event.
     */
    private static final Set<String> OUTBOX_IDENTITY_CONSTRAINTS =
            Set.of("event_outbox_pkey", "event_outbox_idempotency_key_key");

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleBadRequest(IllegalArgumentException exception,
                                                          HttpServletRequest request) {
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of("INVALID_REQUEST", exception.getMessage(), interactionId(request)));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleConflict(IllegalStateException exception,
                                                        HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of("CONFLICT", exception.getMessage(), interactionId(request)));
    }

    /**
     * A concurrent change to the same consent is the caller's to retry (409), never a server fault (500).
     */
    @ExceptionHandler({OptimisticLockingFailureException.class, PessimisticLockingFailureException.class})
    public ResponseEntity<ErrorResponse> handleConcurrentModification(RuntimeException exception,
                                                                      HttpServletRequest request) {
        return concurrentModification(request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(DataIntegrityViolationException exception,
                                                                      HttpServletRequest request) {
        if (violatesOutboxIdentity(exception)) {
            return concurrentModification(request);
        }
        return handleUnexpected(exception, request);
    }

    @ExceptionHandler(ConsentAccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(ConsentAccessDeniedException exception,
                                                            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of("FORBIDDEN", "Access to the consent is not permitted", interactionId(request)));
    }

    /**
     * Rejected input that does not implement {@link org.springframework.web.ErrorResponse}: a generic 400 that
     * echoes nothing (the exception messages can carry the raw value or parser detail).
     */
    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            jakarta.validation.ConstraintViolationException.class})
    public ResponseEntity<ErrorResponse> handleInvalidInput(Exception exception, HttpServletRequest request) {
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of("INVALID_REQUEST", INVALID_REQUEST_MESSAGE, interactionId(request)));
    }

    @ExceptionHandler(InternalAuthenticationException.class)
    public ResponseEntity<ErrorResponse> handleInternalAuthentication(InternalAuthenticationException exception,
                                                                      HttpServletRequest request) {
        HttpStatus status = exception.isThrottled() ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.UNAUTHORIZED;
        String code = exception.isThrottled() ? "AUTH_RATE_LIMITED" : "INVALID_CREDENTIALS";
        return ResponseEntity.status(status)
                .body(ErrorResponse.of(code, exception.getMessage(), interactionId(request)));
    }

    @ExceptionHandler(InternalTokenUnauthorizedException.class)
    public ResponseEntity<ErrorResponse> handleTokenUnauthorized(InternalTokenUnauthorizedException exception,
                                                                 HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ErrorResponse.of("UNAUTHORIZED", exception.getMessage(), interactionId(request)));
    }

    /**
     * Spring MVC's own rejections ({@link org.springframework.web.ErrorResponse}: missing header or parameter,
     * failed validation, no handler, wrong method, unsupported or unacceptable media type) keep their status and
     * headers ({@code Allow}, {@code Accept}) with a generic body; anything else is a 500 without detail.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception,
                                                          HttpServletRequest request) {
        if (exception instanceof org.springframework.web.ErrorResponse rejection) {
            return frameworkRejection(rejection, request);
        }
        return internalError(HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    private static ResponseEntity<ErrorResponse> frameworkRejection(org.springframework.web.ErrorResponse rejection,
                                                                    HttpServletRequest request) {
        HttpStatusCode status = rejection.getStatusCode();
        if (status.is5xxServerError()) {
            return internalError(status, request);
        }
        String interactionId = interactionId(request);
        ErrorResponse body = switch (status.value()) {
            case 404 -> ErrorResponse.of("NOT_FOUND", "Resource not found", interactionId);
            case 405 -> ErrorResponse.of("METHOD_NOT_ALLOWED", "Method not allowed", interactionId);
            case 406 -> ErrorResponse.of("NOT_ACCEPTABLE", "Requested media type is not available", interactionId);
            case 415 -> ErrorResponse.of("UNSUPPORTED_MEDIA_TYPE", "Content type is not supported", interactionId);
            default -> ErrorResponse.of("INVALID_REQUEST", INVALID_REQUEST_MESSAGE, interactionId);
        };
        return ResponseEntity.status(status).headers(rejection.getHeaders()).body(body);
    }

    private static ResponseEntity<ErrorResponse> internalError(HttpStatusCode status, HttpServletRequest request) {
        return ResponseEntity.status(status)
                .body(ErrorResponse.of("INTERNAL_ERROR", "Unexpected error occurred", interactionId(request)));
    }

    private static ResponseEntity<ErrorResponse> concurrentModification(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of("CONCURRENT_MODIFICATION",
                        "Consent was modified concurrently; retry the request", interactionId(request)));
    }

    private static boolean violatesOutboxIdentity(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return OUTBOX_IDENTITY_CONSTRAINTS.contains(violation.getConstraintName().toLowerCase(Locale.ROOT));
            }
        }
        return false;
    }

    /**
     * The interaction id validated or generated by {@link OpenFinanceEventContextFilter}, so error bodies match
     * the echoed response header; the raw request header only when the filter did not run.
     */
    private static String interactionId(HttpServletRequest request) {
        String correlationId = MDC.get(EventContextKeys.CORRELATION_ID);
        return correlationId != null && !correlationId.isBlank()
                ? correlationId
                : request.getHeader(OpenFinanceEventContextFilter.INTERACTION_ID_HEADER);
    }
}
