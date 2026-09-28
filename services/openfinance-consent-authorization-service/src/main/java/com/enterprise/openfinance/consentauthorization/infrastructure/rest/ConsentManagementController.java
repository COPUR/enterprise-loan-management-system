package com.enterprise.openfinance.consentauthorization.infrastructure.rest;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentManagementUseCase;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.ConsentResponse;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.CreateConsentRequest;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto.RevokeConsentRequest;
import com.enterprise.openfinance.consentauthorization.infrastructure.security.JwtConsentRequesterMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Consent API. Every operation runs as the authenticated caller: the validated access token is mapped to a
 * {@link ConsentRequester}, and the use cases bind each consent reference to it (404 for a consent the caller
 * may not see, 403 for a forbidden action).
 */
@RestController
@Validated
@RequestMapping("/open-finance/v1/consents")
public class ConsentManagementController {

    private final ConsentManagementUseCase consentManagementUseCase;
    private final JwtConsentRequesterMapper requesterMapper;
    private final Clock clock;

    public ConsentManagementController(ConsentManagementUseCase consentManagementUseCase,
                                       JwtConsentRequesterMapper requesterMapper,
                                       Clock clock) {
        this.consentManagementUseCase = consentManagementUseCase;
        this.requesterMapper = requesterMapper;
        this.clock = clock;
    }

    @PostMapping
    public ResponseEntity<ConsentResponse> createConsent(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Authorization") @NotBlank String authorization,
            @RequestHeader("DPoP") @NotBlank String dpop,
            @RequestHeader("X-FAPI-Interaction-ID") @NotBlank String interactionId,
            @RequestBody @Valid CreateConsentRequest request) {
        validateSecurityHeaders(authorization, dpop, interactionId);

        CreateConsentCommand command = new CreateConsentCommand(
                request.customerId(),
                request.participantId(),
                normalizeScopes(request.scopes()),
                request.purpose(),
                request.expiresAt()
        );

        var consent = consentManagementUseCase.createConsent(command, requesterMapper.toRequester(jwt));
        var response = ConsentResponse.from(consent, now());
        return ResponseEntity.created(URI.create("/open-finance/v1/consents/" + response.consentId()))
                .body(response);
    }

    @GetMapping("/{consentId}")
    public ResponseEntity<ConsentResponse> getConsent(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Authorization") @NotBlank String authorization,
            @RequestHeader("DPoP") @NotBlank String dpop,
            @RequestHeader("X-FAPI-Interaction-ID") @NotBlank String interactionId,
            @PathVariable @NotBlank String consentId) {
        validateSecurityHeaders(authorization, dpop, interactionId);

        return consentManagementUseCase.getConsent(consentId, requesterMapper.toRequester(jwt))
                .map(consent -> ResponseEntity.ok(ConsentResponse.from(consent, now())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Lists the calling PSU's consents. {@code customerId} is optional: when absent it is taken from the access
     * token, and when present it must be the caller's own customer id (otherwise 403). The canonical OpenAPI
     * still marks it as required; accepting it as optional is a backward-compatible addition (ADR-007), and its
     * removal from the URL, which keeps customer identifiers out of access logs (DDD principles section 7 item 6),
     * is scheduled for the next OpenAPI version.
     */
    @GetMapping
    public ResponseEntity<List<ConsentResponse>> listConsentsByCustomer(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Authorization") @NotBlank String authorization,
            @RequestHeader("DPoP") @NotBlank String dpop,
            @RequestHeader("X-FAPI-Interaction-ID") @NotBlank String interactionId,
            @RequestParam(value = "customerId", required = false) String customerId) {
        validateSecurityHeaders(authorization, dpop, interactionId);

        ConsentRequester requester = requesterMapper.toRequester(jwt);
        String requestedCustomerId = customerId != null ? customerId : requester.customerId();
        List<ConsentResponse> responses = consentManagementUseCase.listConsentsByCustomer(requestedCustomerId, requester)
                .stream()
                .map(consent -> ConsentResponse.from(consent, now()))
                .toList();
        return ResponseEntity.ok(responses);
    }

    @PostMapping("/{consentId}/authorize")
    public ResponseEntity<ConsentResponse> authorizeConsent(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Authorization") @NotBlank String authorization,
            @RequestHeader("DPoP") @NotBlank String dpop,
            @RequestHeader("X-FAPI-Interaction-ID") @NotBlank String interactionId,
            @PathVariable @NotBlank String consentId) {
        validateSecurityHeaders(authorization, dpop, interactionId);

        Optional<ConsentResponse> result = consentManagementUseCase
                .authorizeConsent(consentId, requesterMapper.toRequester(jwt))
                .map(consent -> ConsentResponse.from(consent, now()));
        return result.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    @PatchMapping("/{consentId}/revoke")
    public ResponseEntity<ConsentResponse> revokeConsent(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Authorization") @NotBlank String authorization,
            @RequestHeader("DPoP") @NotBlank String dpop,
            @RequestHeader("X-FAPI-Interaction-ID") @NotBlank String interactionId,
            @PathVariable @NotBlank String consentId,
            @RequestBody @Valid RevokeConsentRequest request) {
        validateSecurityHeaders(authorization, dpop, interactionId);

        Optional<ConsentResponse> result = consentManagementUseCase
                .revokeConsent(consentId, request.reason(), requesterMapper.toRequester(jwt))
                .map(consent -> ConsentResponse.from(consent, now()));
        return result.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    private void validateSecurityHeaders(String authorization, String dpop, String interactionId) {
        if (!authorization.startsWith("DPoP ")) {
            throw new IllegalArgumentException("Authorization header must use DPoP token type");
        }
        if (dpop.isBlank()) {
            throw new IllegalArgumentException("DPoP header is required");
        }
        if (interactionId.isBlank()) {
            throw new IllegalArgumentException("X-FAPI-Interaction-ID header is required");
        }
    }

    private static Set<String> normalizeScopes(Set<String> scopes) {
        return scopes.stream()
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .map(String::toUpperCase)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    private Instant now() {
        return Instant.now(clock);
    }
}
