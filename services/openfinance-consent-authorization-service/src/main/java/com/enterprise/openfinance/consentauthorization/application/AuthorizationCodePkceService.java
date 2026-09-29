package com.enterprise.openfinance.consentauthorization.application;

import com.enterprise.openfinance.consentauthorization.domain.command.AuthorizeWithPkceCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.ExchangeAuthorizationCodeCommand;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthError;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthGrantException;
import com.enterprise.openfinance.consentauthorization.domain.model.AuthorizationCodeGrant;
import com.enterprise.openfinance.consentauthorization.domain.model.AuthorizationRedirect;
import com.enterprise.openfinance.consentauthorization.domain.model.RegisteredOAuthClient;
import com.enterprise.openfinance.consentauthorization.domain.model.TokenResult;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentManagementUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.in.PkceAuthorizationUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.out.AuthorizationCodeStore;
import com.enterprise.openfinance.consentauthorization.domain.port.out.OAuthClientRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
    private final PkceSettings settings;
    private final Clock clock;
    private final SecureRandom secureRandom;

    public AuthorizationCodePkceService(ConsentManagementUseCase consentManagementUseCase,
                                        AuthorizationCodeStore authorizationCodeStore,
                                        PkceService pkceService,
                                        OAuthClientRegistry clientRegistry,
                                        PkceSettings settings,
                                        Clock clock,
                                        SecureRandom secureRandom) {
        this.consentManagementUseCase = consentManagementUseCase;
        this.authorizationCodeStore = authorizationCodeStore;
        this.pkceService = pkceService;
        this.clientRegistry = clientRegistry;
        this.settings = settings;
        this.clock = clock;
        this.secureRandom = secureRandom;
    }

    @Override
    public AuthorizationRedirect authorize(AuthorizeWithPkceCommand command) {
        // An unknown client or an unregistered redirect URI is reported directly and never redirected to.
        RegisteredOAuthClient client = clientRegistry.findByClientId(command.clientId())
                .orElseThrow(() -> new OAuthGrantException(
                        OAuthError.UNAUTHORIZED_CLIENT, "client is not registered"));
        if (!client.allowsRedirectUri(command.redirectUri())) {
            throw new OAuthGrantException(
                    OAuthError.INVALID_REQUEST, "redirect_uri is not registered for client");
        }
        if (!"code".equals(command.responseType())) {
            throw new OAuthGrantException(OAuthError.UNSUPPORTED_RESPONSE_TYPE, "response_type must be code");
        }
        if (!"S256".equals(command.codeChallengeMethod())) {
            throw new OAuthGrantException(OAuthError.INVALID_REQUEST, "code_challenge_method must be S256");
        }

        Set<String> requiredScopes = normalizeScopes(command.scope());
        boolean hasConsent = consentManagementUseCase.canIssueAuthorizationCode(
                command.consentId(), client.participantId(), requiredScopes);
        if (!hasConsent) {
            throw new OAuthGrantException(OAuthError.ACCESS_DENIED, "consent is not active for requested scopes");
        }

        Instant issuedAt = Instant.now(clock);
        Instant expiresAt = issuedAt.plus(settings.authorizationCodeTtl());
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
            throw new OAuthGrantException(
                    OAuthError.UNSUPPORTED_GRANT_TYPE, "grant_type must be authorization_code");
        }
        RegisteredOAuthClient client = clientRegistry.findByClientId(command.clientId())
                .orElseThrow(() -> new OAuthGrantException(
                        OAuthError.INVALID_CLIENT, "client is not registered"));

        AuthorizationCodeGrant grant = authorizationCodeStore.findByCodeForUpdate(command.code())
                .orElseThrow(() -> new OAuthGrantException(
                        OAuthError.INVALID_GRANT, "authorization code is invalid"));

        Instant now = Instant.now(clock);
        if (grant.isConsumed()) {
            throw new OAuthGrantException(
                    OAuthError.INVALID_GRANT, "authorization code has already been consumed");
        }
        if (grant.isExpired(now)) {
            throw new OAuthGrantException(OAuthError.INVALID_GRANT, "authorization code expired");
        }
        if (!grant.matchesClientAndRedirect(command.clientId(), command.redirectUri())) {
            throw new OAuthGrantException(OAuthError.INVALID_GRANT, "client_id or redirect_uri mismatch");
        }
        if (!pkceService.verifyCodeChallenge(command.codeVerifier(), grant.getCodeChallenge())) {
            throw new OAuthGrantException(
                    OAuthError.INVALID_GRANT, "code_verifier does not match code_challenge");
        }
        // Consent validation precedes the state change (outbox HLD section 11.4) and holds for this transaction.
        if (!consentManagementUseCase.canIssueAuthorizationCode(
                grant.getConsentId(), client.participantId(), normalizeScopes(grant.getScope()))) {
            throw new OAuthGrantException(
                    OAuthError.INVALID_GRANT, "consent is no longer active for this authorization code");
        }

        grant.consume(now);
        authorizationCodeStore.save(grant);

        return new TokenResult(
                generateOpaqueToken(48),
                "Bearer",
                settings.accessTokenTtl().toSeconds(),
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
