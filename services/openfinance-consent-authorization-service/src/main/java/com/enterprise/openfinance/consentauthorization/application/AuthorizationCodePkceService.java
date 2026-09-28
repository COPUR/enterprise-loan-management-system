package com.enterprise.openfinance.consentauthorization.application;

import com.enterprise.openfinance.consentauthorization.domain.command.AuthorizeWithPkceCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.ExchangeAuthorizationCodeCommand;
import com.enterprise.openfinance.consentauthorization.domain.model.AuthorizationCodeGrant;
import com.enterprise.openfinance.consentauthorization.domain.model.AuthorizationRedirect;
import com.enterprise.openfinance.consentauthorization.domain.model.RegisteredOAuthClient;
import com.enterprise.openfinance.consentauthorization.domain.model.TokenResult;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentManagementUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.in.PkceAuthorizationUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.out.AuthorizationCodeStore;
import com.enterprise.openfinance.consentauthorization.domain.port.out.OAuthClientRegistry;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.OAuth2PkceProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.rest.OAuthException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Embedded authorization-code/PKCE issuer. It is non-production tooling: the Keycloak FAPI realm is the
 * authorization server (PAR, private_key_jwt, DPoP-bound issuance), so this service exists only when
 * {@code openfinance.security.oauth2.embedded-authorization-server-enabled=true} under an approved ADR-015
 * exception.
 * <p>
 * A code is issued only to a registered client, for a redirect URI registered for that client (exact match),
 * with {@code response_type=code} and {@code code_challenge_method=S256} (case-sensitive), and only for a
 * consent that is authorized, active, held by the client's participant and covers the requested scopes. This
 * endpoint does not authenticate the PSU itself: the "authenticated PSU" requirement is met through the
 * consent, because a code can only be issued for a consent the PSU has already authorized, and the consent API
 * accepts that authorization only from the PSU in the bank's first-party channel with strong customer
 * authentication. A code therefore cannot exist for a consent the PSU has not approved with SCA.
 * <p>
 * The exchange checks the consent again before the code is consumed, so a code outstanding when the consent is
 * revoked or expires cannot be redeemed. Locks are always taken in the order code grant (row lock), then consent
 * (share lock); a revoke locks only the consent, so the two cannot deadlock and they serialize.
 */
@Service
@Transactional
@ConditionalOnProperty(
        prefix = "openfinance.security.oauth2",
        name = "embedded-authorization-server-enabled",
        havingValue = "true")
public class AuthorizationCodePkceService implements PkceAuthorizationUseCase {

    private final ConsentManagementUseCase consentManagementUseCase;
    private final AuthorizationCodeStore authorizationCodeStore;
    private final PkceService pkceService;
    private final OAuthClientRegistry clientRegistry;
    private final OAuth2PkceProperties properties;
    private final Clock clock;
    private final SecureRandom secureRandom;

    public AuthorizationCodePkceService(ConsentManagementUseCase consentManagementUseCase,
                                        AuthorizationCodeStore authorizationCodeStore,
                                        PkceService pkceService,
                                        OAuthClientRegistry clientRegistry,
                                        OAuth2PkceProperties properties,
                                        Clock clock,
                                        SecureRandom secureRandom) {
        this.consentManagementUseCase = consentManagementUseCase;
        this.authorizationCodeStore = authorizationCodeStore;
        this.pkceService = pkceService;
        this.clientRegistry = clientRegistry;
        this.properties = properties;
        this.clock = clock;
        this.secureRandom = secureRandom;
    }

    @Override
    public AuthorizationRedirect authorize(AuthorizeWithPkceCommand command) {
        // An unknown client or an unregistered redirect URI is reported directly and never redirected to.
        RegisteredOAuthClient client = clientRegistry.findByClientId(command.clientId())
                .orElseThrow(() -> new OAuthException(
                        "unauthorized_client", "client is not registered", HttpStatus.BAD_REQUEST));
        if (!client.allowsRedirectUri(command.redirectUri())) {
            throw new OAuthException(
                    "invalid_request", "redirect_uri is not registered for client", HttpStatus.BAD_REQUEST);
        }
        if (!"code".equals(command.responseType())) {
            throw new OAuthException("unsupported_response_type", "response_type must be code", HttpStatus.BAD_REQUEST);
        }
        if (!"S256".equals(command.codeChallengeMethod())) {
            throw new OAuthException("invalid_request", "code_challenge_method must be S256", HttpStatus.BAD_REQUEST);
        }

        Set<String> requiredScopes = normalizeScopes(command.scope());
        boolean hasConsent = consentManagementUseCase.canIssueAuthorizationCode(
                command.consentId(), client.participantId(), requiredScopes);
        if (!hasConsent) {
            throw new OAuthException("access_denied", "consent is not active for requested scopes", HttpStatus.FORBIDDEN);
        }

        Instant issuedAt = Instant.now(clock);
        Instant expiresAt = issuedAt.plus(properties.getAuthorizationCodeTtl());
        String code = generateOpaqueToken(32);

        AuthorizationCodeGrant grant = new AuthorizationCodeGrant(
                code,
                command.clientId(),
                command.redirectUri(),
                command.scope(),
                command.consentId(),
                command.codeChallenge(),
                command.codeChallengeMethod(),
                issuedAt,
                expiresAt
        );

        authorizationCodeStore.save(grant);

        String redirectUri = redirectWithCode(command.redirectUri(), code, command.state());

        return new AuthorizationRedirect(code, command.state(), redirectUri, expiresAt);
    }

    @Override
    public TokenResult exchange(ExchangeAuthorizationCodeCommand command) {
        if (!"authorization_code".equals(command.grantType())) {
            throw new OAuthException("unsupported_grant_type", "grant_type must be authorization_code", HttpStatus.BAD_REQUEST);
        }
        RegisteredOAuthClient client = clientRegistry.findByClientId(command.clientId())
                .orElseThrow(() -> new OAuthException(
                        "invalid_client", "client is not registered", HttpStatus.UNAUTHORIZED));

        AuthorizationCodeGrant grant = authorizationCodeStore.findByCodeForUpdate(command.code())
                .orElseThrow(() -> new OAuthException("invalid_grant", "authorization code is invalid", HttpStatus.BAD_REQUEST));

        Instant now = Instant.now(clock);
        if (grant.isConsumed()) {
            throw new OAuthException("invalid_grant", "authorization code has already been consumed", HttpStatus.BAD_REQUEST);
        }
        if (grant.isExpired(now)) {
            throw new OAuthException("invalid_grant", "authorization code expired", HttpStatus.BAD_REQUEST);
        }
        if (!grant.matchesClientAndRedirect(command.clientId(), command.redirectUri())) {
            throw new OAuthException("invalid_grant", "client_id or redirect_uri mismatch", HttpStatus.BAD_REQUEST);
        }
        if (!pkceService.verifyCodeChallenge(command.codeVerifier(), grant.getCodeChallenge())) {
            throw new OAuthException("invalid_grant", "code_verifier does not match code_challenge", HttpStatus.BAD_REQUEST);
        }
        // Consent validation precedes the state change (outbox HLD section 11.4) and holds for this transaction.
        if (!consentManagementUseCase.canIssueAuthorizationCode(
                grant.getConsentId(), client.participantId(), normalizeScopes(grant.getScope()))) {
            throw new OAuthException(
                    "invalid_grant", "consent is no longer active for this authorization code", HttpStatus.BAD_REQUEST);
        }

        grant.consume(now);
        authorizationCodeStore.save(grant);

        return new TokenResult(
                generateOpaqueToken(48),
                "Bearer",
                properties.getAccessTokenTtl().toSeconds(),
                generateOpaqueToken(48),
                grant.getScope()
        );
    }

    /**
     * Appends {@code code} and {@code state} to the registered redirect URI. The registered URI is treated as
     * already encoded, so percent-encoding it carries (for example {@code %2F}) is not encoded a second time;
     * only the two parameter values are encoded, and strictly, so reserved characters in {@code state} cannot
     * add or alter query parameters.
     */
    private static String redirectWithCode(String registeredRedirectUri, String code, String state) {
        return UriComponentsBuilder.fromUriString(registeredRedirectUri)
                .queryParam("code", strictlyEncoded(code))
                .queryParamIfPresent("state", Optional.ofNullable(state)
                        .filter(value -> !value.isBlank())
                        .map(AuthorizationCodePkceService::strictlyEncoded))
                .build(true)
                .toUriString();
    }

    private static String strictlyEncoded(String value) {
        return UriUtils.encode(value, StandardCharsets.UTF_8);
    }

    private String generateOpaqueToken(int bytes) {
        byte[] raw = new byte[bytes];
        secureRandom.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    private static Set<String> normalizeScopes(String scope) {
        Set<String> normalized = new LinkedHashSet<>();
        for (String candidate : scope.split("\\s+")) {
            String value = candidate.trim();
            if (!value.isBlank()) {
                normalized.add(value.toUpperCase(Locale.ROOT));
            }
        }
        return normalized;
    }
}
