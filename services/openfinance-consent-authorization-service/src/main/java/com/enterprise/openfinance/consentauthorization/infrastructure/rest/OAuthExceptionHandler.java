package com.enterprise.openfinance.consentauthorization.infrastructure.rest;

import com.enterprise.openfinance.consentauthorization.domain.exception.InvalidAuthorizationGrantException;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthError;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthGrantException;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.OAuthErrorResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * OAuth 2.0 error responses (RFC 6749 section 5.2) for the embedded authorization-server endpoints, which must not
 * answer in the consent API's error format. It applies only to {@link PkceAuthorizationController} and exists only
 * when that controller does; ordered first, so it wins over {@link ConsentExceptionHandler} there.
 * <ul>
 *     <li>A refused request keeps its OAuth error; this adapter chooses the status: {@code invalid_client} is 401
 *     (RFC 6749 section 5.2), {@code access_denied} is 403, every other error is 400.</li>
 *     <li>A malformed {@code code_verifier} is {@code invalid_grant}, like one that does not match the challenge
 *     (RFC 7636 section 4.6).</li>
 *     <li>A missing, repeated or malformed parameter is {@code invalid_request} with a generic description.</li>
 *     <li>Anything else is {@code server_error} without detail.</li>
 * </ul>
 */
@RestControllerAdvice(assignableTypes = PkceAuthorizationController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(
        prefix = "openfinance.security.oauth2",
        name = "embedded-authorization-server-enabled",
        havingValue = "true")
public class OAuthExceptionHandler {

    static final String INVALID_REQUEST_DESCRIPTION = "The request is missing a required parameter or is malformed";

    @ExceptionHandler(OAuthGrantException.class)
    public ResponseEntity<OAuthErrorResponse> handleOAuthGrantException(OAuthGrantException exception) {
        return ResponseEntity.status(status(exception.getError()))
                .body(OAuthErrorResponse.of(exception.getError().code(), exception.getMessage()));
    }

    static HttpStatus status(OAuthError error) {
        return switch (error) {
            case INVALID_CLIENT -> HttpStatus.UNAUTHORIZED;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST, UNAUTHORIZED_CLIENT, UNSUPPORTED_RESPONSE_TYPE, INVALID_GRANT,
                 UNSUPPORTED_GRANT_TYPE -> HttpStatus.BAD_REQUEST;
        };
    }

    @ExceptionHandler(InvalidAuthorizationGrantException.class)
    public ResponseEntity<OAuthErrorResponse> handleInvalidGrant(InvalidAuthorizationGrantException exception) {
        return ResponseEntity.badRequest()
                .body(OAuthErrorResponse.of("invalid_grant", exception.getMessage()));
    }

    @ExceptionHandler({IllegalArgumentException.class, jakarta.validation.ConstraintViolationException.class})
    public ResponseEntity<OAuthErrorResponse> handleInvalidRequest(Exception exception) {
        return invalidRequest();
    }

    /**
     * Spring MVC's client-side rejections (missing parameter, failed method validation, unsupported media type)
     * are {@code invalid_request}; everything else is {@code server_error}.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<OAuthErrorResponse> handleUnexpected(Exception exception) {
        if (exception instanceof org.springframework.web.ErrorResponse rejection
                && rejection.getStatusCode().is4xxClientError()) {
            return invalidRequest();
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(OAuthErrorResponse.of("server_error", "The authorization server encountered an unexpected error"));
    }

    private static ResponseEntity<OAuthErrorResponse> invalidRequest() {
        return ResponseEntity.badRequest()
                .body(OAuthErrorResponse.of("invalid_request", INVALID_REQUEST_DESCRIPTION));
    }
}
