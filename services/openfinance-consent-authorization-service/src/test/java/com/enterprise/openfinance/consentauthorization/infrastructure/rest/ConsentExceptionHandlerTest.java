package com.enterprise.openfinance.consentauthorization.infrastructure.rest;

import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ErrorResponse;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.exception.InternalAuthenticationException;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("unit")
class ConsentExceptionHandlerTest {

    private final ConsentExceptionHandler handler = new ConsentExceptionHandler();

    /**
     * Spring's own exception resolution (not a direct method call), so the tests prove which handler the
     * annotations select for each framework exception.
     */
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new RejectingController())
            .setControllerAdvice(handler)
            .build();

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

    @Test
    void mapsMissingRequestHeaderToBadRequest() throws Exception {
        mockMvc.perform(get("/requires-header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request is invalid"));
    }

    @Test
    void mapsMissingParameterTypeMismatchAndUnreadableBodyToBadRequest() throws Exception {
        mockMvc.perform(get("/typed"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mockMvc.perform(get("/typed").queryParam("count", "1' OR '1'='1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(content().string(not(containsString("OR"))));
        mockMvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{\"expiresAt\":\"not-a-date\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request is invalid"));
    }

    @Test
    void mapsConstraintViolationToBadRequest() throws Exception {
        mockMvc.perform(get("/constraint-violation"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request is invalid"));
    }

    @Test
    void mapsErrorResponseToItsStatus() throws Exception {
        mockMvc.perform(get("/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Resource not found"));
        mockMvc.perform(delete("/body"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        mockMvc.perform(post("/body").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(header().exists(HttpHeaders.ACCEPT))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
        mockMvc.perform(get("/not-acceptable"))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.code").value("NOT_ACCEPTABLE"));
        mockMvc.perform(get("/conflict-status"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void frameworkServerErrorKeepsItsStatusWithAGenericBody() throws Exception {
        mockMvc.perform(get("/unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Unexpected error occurred"));
    }

    @Test
    void mapsInternalAuthenticationFailureTo401AndThrottlingTo429() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);

        ResponseEntity<ErrorResponse> invalid = handler.handleInternalAuthentication(
                new InternalAuthenticationException("Invalid credentials"), request);
        ResponseEntity<ErrorResponse> throttled = handler.handleInternalAuthentication(
                new InternalAuthenticationException("Too many attempts", true), request);

        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(invalid.getBody()).isNotNull();
        assertThat(invalid.getBody().code()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(throttled.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(throttled.getBody()).isNotNull();
        assertThat(throttled.getBody().code()).isEqualTo("AUTH_RATE_LIMITED");
    }

    private static DataIntegrityViolationException integrityViolation(String constraint) {
        return new DataIntegrityViolationException("could not execute statement",
                new org.hibernate.exception.ConstraintViolationException(
                        "duplicate key value violates unique constraint",
                        new SQLException("duplicate key", "23505"),
                        constraint));
    }

    @RestController
    static class RejectingController {

        @GetMapping("/requires-header")
        String requiresHeader(@RequestHeader("X-FAPI-Interaction-ID") String interactionId) {
            return interactionId;
        }

        @GetMapping("/typed")
        int typed(@RequestParam("count") int count) {
            return count;
        }

        @PostMapping(value = "/body", consumes = MediaType.APPLICATION_JSON_VALUE)
        String body(@RequestBody Payload payload) {
            return payload.toString();
        }

        @GetMapping("/constraint-violation")
        String constraintViolation() {
            throw new jakarta.validation.ConstraintViolationException("consentId: must match", Set.of());
        }

        @GetMapping("/not-acceptable")
        String notAcceptable() throws org.springframework.web.HttpMediaTypeNotAcceptableException {
            throw new org.springframework.web.HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON));
        }

        @GetMapping("/conflict-status")
        String conflictStatus() {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }

        @GetMapping("/unavailable")
        String unavailable() {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "backend detail that must not leak");
        }

        record Payload(Instant expiresAt) {
        }
    }
}
