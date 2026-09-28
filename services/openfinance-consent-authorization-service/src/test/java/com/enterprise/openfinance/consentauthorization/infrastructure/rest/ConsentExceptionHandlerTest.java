package com.enterprise.openfinance.consentauthorization.infrastructure.rest;

import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class ConsentExceptionHandlerTest {

    private final ConsentExceptionHandler handler = new ConsentExceptionHandler();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void errorBodyCarriesFilterCorrelationIdBeforeRequestHeader() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-FAPI-Interaction-ID")).thenReturn(null);
        MDC.put("correlationId", "0b8f5a3c-2d4e-4f6a-8b9c-1d2e3f4a5b6c");

        ResponseEntity<ErrorResponse> response = handler.handleBadRequest(
                new IllegalArgumentException("invalid request payload"),
                request
        );

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().interactionId()).isEqualTo("0b8f5a3c-2d4e-4f6a-8b9c-1d2e3f4a5b6c");
    }

    @Test
    void shouldMapIllegalArgumentExceptionToBadRequest() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-FAPI-Interaction-ID")).thenReturn("ix-001");

        ResponseEntity<ErrorResponse> response = handler.handleBadRequest(
                new IllegalArgumentException("invalid request payload"),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("INVALID_REQUEST");
        assertThat(response.getBody().message()).isEqualTo("invalid request payload");
        assertThat(response.getBody().interactionId()).isEqualTo("ix-001");
    }

    @Test
    void shouldMapIllegalStateExceptionToConflict() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-FAPI-Interaction-ID")).thenReturn("ix-002");

        ResponseEntity<ErrorResponse> response = handler.handleConflict(
                new IllegalStateException("consent expired"),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("CONFLICT");
        assertThat(response.getBody().message()).isEqualTo("consent expired");
        assertThat(response.getBody().interactionId()).isEqualTo("ix-002");
    }

    @Test
    void shouldMapConsentAccessDeniedToForbiddenWithoutEchoingIdentifiers() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-FAPI-Interaction-ID")).thenReturn("ix-004");

        ResponseEntity<ErrorResponse> response = handler.handleAccessDenied(
                new ConsentAccessDeniedException(),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("FORBIDDEN");
        assertThat(response.getBody().message()).isEqualTo("Access to the consent is not permitted");
        assertThat(response.getBody().interactionId()).isEqualTo("ix-004");
    }

    @Test
    void shouldMapUnexpectedExceptionToInternalServerError() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-FAPI-Interaction-ID")).thenReturn("ix-003");

        ResponseEntity<ErrorResponse> response = handler.handleUnexpected(
                new RuntimeException("boom"),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.getBody().message()).isEqualTo("Unexpected error occurred");
        assertThat(response.getBody().interactionId()).isEqualTo("ix-003");
    }

    @Test
    void mapsOptimisticLockFailureToConflict() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-FAPI-Interaction-ID")).thenReturn("ix-005");

        for (RuntimeException lockFailure : List.of(
                new ObjectOptimisticLockingFailureException("ConsentJpaEntity", "CONSENT-1"),
                new OptimisticLockingFailureException("row was updated by another transaction"),
                new PessimisticLockingFailureException("could not obtain lock"))) {
            ResponseEntity<ErrorResponse> response = handler.handleConcurrentModification(lockFailure, request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().code()).isEqualTo("CONCURRENT_MODIFICATION");
            assertThat(response.getBody().message()).isEqualTo("Consent was modified concurrently; retry the request");
            assertThat(response.getBody().interactionId()).isEqualTo("ix-005");
        }
    }

    @Test
    void mapsOutboxDuplicateToConflict() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);

        for (String constraint : List.of("event_outbox_pkey", "event_outbox_idempotency_key_key")) {
            ResponseEntity<ErrorResponse> response = handler.handleDataIntegrityViolation(
                    integrityViolation(constraint), request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().code()).isEqualTo("CONCURRENT_MODIFICATION");
        }
    }

    @Test
    void otherIntegrityViolationsStayServerErrorsWithoutDetails() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);

        ResponseEntity<ErrorResponse> response = handler.handleDataIntegrityViolation(
                integrityViolation("chk_consent_expiry"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.getBody().message()).isEqualTo("Unexpected error occurred");
    }

    @Test
    void integrityViolationWithoutNamedConstraintStaysServerError() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);

        for (DataIntegrityViolationException violation : List.of(
                new DataIntegrityViolationException("no driver detail"),
                new DataIntegrityViolationException("unnamed constraint",
                        new org.hibernate.exception.ConstraintViolationException(
                                "violation", new SQLException("violation", "23505"), null)))) {
            ResponseEntity<ErrorResponse> response = handler.handleDataIntegrityViolation(violation, request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @Test
    void blankFilterCorrelationIdFallsBackToRequestHeader() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getHeader("X-FAPI-Interaction-ID")).thenReturn("ix-006");
        MDC.put("correlationId", " ");

        ResponseEntity<ErrorResponse> response = handler.handleConcurrentModification(
                new OptimisticLockingFailureException("stale"), request);

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().interactionId()).isEqualTo("ix-006");
    }

    private static DataIntegrityViolationException integrityViolation(String constraint) {
        return new DataIntegrityViolationException("could not execute statement",
                new org.hibernate.exception.ConstraintViolationException(
                        "duplicate key value violates unique constraint",
                        new SQLException("duplicate key", "23505"),
                        constraint));
    }
}
