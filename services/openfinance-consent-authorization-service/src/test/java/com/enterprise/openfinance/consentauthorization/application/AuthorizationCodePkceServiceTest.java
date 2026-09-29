package com.enterprise.openfinance.consentauthorization.application;

import com.enterprise.openfinance.consentauthorization.domain.command.AuthorizeWithPkceCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.ExchangeAuthorizationCodeCommand;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthError;
import com.enterprise.openfinance.consentauthorization.domain.exception.OAuthGrantException;
import com.enterprise.openfinance.consentauthorization.domain.model.AuthorizationCodeGrant;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.model.RegisteredOAuthClient;
import com.enterprise.openfinance.consentauthorization.domain.port.out.AuthorizationCodeStore;
import com.enterprise.openfinance.consentauthorization.domain.port.out.OAuthClientRegistry;
import com.enterprise.openfinance.consentauthorization.infrastructure.persistence.InMemoryConsentStore;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Classical tests: the real consent service and in-memory adapters, so the consent-participant binding is
 * exercised end to end rather than through a stubbed answer.
 */
@Tag("unit")
class AuthorizationCodePkceServiceTest {

    private static final Instant NOW = Instant.parse("2026-02-11T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String CLIENT_ID = "client-app";
    private static final String PARTICIPANT_ID = "TPP-01";
    private static final String REDIRECT_URI = "https://tpp.example/callback";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CUSTOMER_ID = "CUST-PKCE-1";

    private final InMemoryConsentStore consentStore = new InMemoryConsentStore();
    private final ConsentManagementService consentService =
            new ConsentManagementService(consentStore, event -> { }, CLOCK);
    private final InMemoryAuthorizationCodeStoreStub codeStore = new InMemoryAuthorizationCodeStoreStub();
    private final PkceService pkceService = new PkceService(AuthorizationCodePkceServiceTest::sha256, new SecureRandom());

    @Test
    void shouldIssueAndExchangeAuthorizationCode() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String consentId = authorizedConsent(PARTICIPANT_ID);

        var redirect = service.authorize(authorizeCommand(consentId, "state-1"));

        assertThat(redirect.redirectUri())
                .isEqualTo(REDIRECT_URI + "?code=" + redirect.code() + "&state=state-1");
        assertThat(redirect.expiresAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(codeStore.findByCode(redirect.code())).isPresent();

        var token = service.exchange(exchangeCommand(redirect.code(), CLIENT_ID));

        assertThat(token.tokenType()).isEqualTo("Bearer");
        assertThat(token.accessToken()).isNotBlank();
        assertThat(token.refreshToken()).isNotBlank();
    }

    @Test
    void shouldRejectAuthorizationWhenConsentIsNotActive() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String pendingConsentId = consentService.createConsent(consentCommand(PARTICIPANT_ID), tpp(PARTICIPANT_ID))
                .getConsentId();

        assertOAuthError(() -> service.authorize(authorizeCommand(pendingConsentId, null)), OAuthError.ACCESS_DENIED);
        assertThat(codeStore.isEmpty()).isTrue();
    }

    @Test
    void rejectsUnregisteredClient() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String consentId = authorizedConsent(PARTICIPANT_ID);

        assertOAuthError(() -> service.authorize(new AuthorizeWithPkceCommand(
                "code", "unregistered-app", REDIRECT_URI, "ReadAccounts", null, consentId,
                challenge(), "S256")), OAuthError.UNAUTHORIZED_CLIENT);
        assertThat(codeStore.isEmpty()).isTrue();
    }

    @Test
    void rejectsRedirectUriNotExactlyRegistered() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String consentId = authorizedConsent(PARTICIPANT_ID);

        for (String candidate : List.of("https://tpp.example/callback/", "https://evil.example/callback",
                "https://tpp.example/callback?next=https://evil.example")) {
            assertOAuthError(() -> service.authorize(new AuthorizeWithPkceCommand(
                    "code", CLIENT_ID, candidate, "ReadAccounts", null, consentId,
                    challenge(), "S256")), OAuthError.INVALID_REQUEST);
        }
        assertThat(codeStore.isEmpty()).isTrue();
    }

    @Test
    void rejectsConsentHeldByAnotherParticipant() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String foreignConsentId = authorizedConsent("TPP-OTHER");

        assertOAuthError(() -> service.authorize(authorizeCommand(foreignConsentId, null)), OAuthError.ACCESS_DENIED);
        assertThat(codeStore.isEmpty()).isTrue();
    }

    @Test
    void rejectsLowercaseS256AndUppercaseCode() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String consentId = authorizedConsent(PARTICIPANT_ID);

        assertOAuthError(() -> service.authorize(new AuthorizeWithPkceCommand(
                "code", CLIENT_ID, REDIRECT_URI, "ReadAccounts", null, consentId,
                challenge(), "s256")), OAuthError.INVALID_REQUEST);
        assertOAuthError(() -> service.authorize(new AuthorizeWithPkceCommand(
                "CODE", CLIENT_ID, REDIRECT_URI, "ReadAccounts", null, consentId,
                challenge(), "S256")), OAuthError.UNSUPPORTED_RESPONSE_TYPE);
        assertThat(codeStore.isEmpty()).isTrue();
    }

    @Test
    void encodesStateWithReservedCharacters() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String consentId = authorizedConsent(PARTICIPANT_ID);

        var redirect = service.authorize(authorizeCommand(consentId, "a b&c=d+e#f"));

        assertThat(redirect.redirectUri())
                .isEqualTo(REDIRECT_URI + "?code=" + redirect.code() + "&state=a%20b%26c%3Dd%2Be%23f");
        assertThat(redirect.state()).isEqualTo("a b&c=d+e#f");
    }

    @Test
    void preservesPreEncodedRegisteredRedirect() {
        String registered = "https://tpp.example/cb%2Fnested?tenant=a%20b";
        AuthorizationCodePkceService service = service(registry(client(registered)));
        String consentId = authorizedConsent(PARTICIPANT_ID);

        var redirect = service.authorize(new AuthorizeWithPkceCommand(
                "code", CLIENT_ID, registered, "ReadAccounts", "s1", consentId, challenge(), "S256"));

        assertThat(redirect.redirectUri()).isEqualTo(registered + "&code=" + redirect.code() + "&state=s1");
    }

    @Test
    void rejectsTokenExchangeForUnregisteredClient() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String code = service.authorize(authorizeCommand(authorizedConsent(PARTICIPANT_ID), null)).code();

        assertOAuthError(() -> service.exchange(exchangeCommand(code, "unregistered-app")), OAuthError.INVALID_CLIENT);
        assertThat(codeStore.findByCode(code)).map(AuthorizationCodeGrant::isConsumed).contains(false);
    }

    @Test
    void exchangeFailsWhenConsentRevokedAfterCodeIssued() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String consentId = authorizedConsent(PARTICIPANT_ID);
        String code = service.authorize(authorizeCommand(consentId, null)).code();

        consentService.revokeConsent(consentId, "Customer request", tpp(PARTICIPANT_ID));

        assertOAuthError(() -> service.exchange(exchangeCommand(code, CLIENT_ID)), OAuthError.INVALID_GRANT);
        assertThat(codeStore.findByCode(code))
                .as("a code refused for its consent is not consumed")
                .map(AuthorizationCodeGrant::isConsumed)
                .contains(false);
    }

    @Test
    void shouldRejectCodeReplay() {
        AuthorizationCodePkceService service = service(registry(client(REDIRECT_URI)));
        String code = service.authorize(authorizeCommand(authorizedConsent(PARTICIPANT_ID), null)).code();

        service.exchange(exchangeCommand(code, CLIENT_ID));

        assertThatThrownBy(() -> service.exchange(exchangeCommand(code, CLIENT_ID)))
                .isInstanceOf(OAuthGrantException.class)
                .hasMessageContaining("already been consumed");
    }

    private AuthorizationCodePkceService service(OAuthClientRegistry registry) {
        return new AuthorizationCodePkceService(
                consentService,
                codeStore,
                pkceService,
                registry,
                new PkceSettings(Duration.ofSeconds(60), Duration.ofMinutes(15)),
                CLOCK,
                new SecureRandom());
    }

    private String authorizedConsent(String participantId) {
        Consent consent = consentService.createConsent(consentCommand(participantId), tpp(participantId));
        consentService.authorizeConsent(consent.getConsentId(), new ConsentRequester(CUSTOMER_ID, "portal", true, true));
        return consent.getConsentId();
    }

    private static ConsentRequester tpp(String participantId) {
        return new ConsentRequester(null, participantId, false, false);
    }

    private static CreateConsentCommand consentCommand(String participantId) {
        return new CreateConsentCommand(
                CUSTOMER_ID, participantId, Set.of("ReadAccounts", "ReadBalances"), "PFM", NOW.plusSeconds(3600));
    }

    private AuthorizeWithPkceCommand authorizeCommand(String consentId, String state) {
        return new AuthorizeWithPkceCommand(
                "code", CLIENT_ID, REDIRECT_URI, "ReadAccounts ReadBalances", state, consentId, challenge(), "S256");
    }

    private static ExchangeAuthorizationCodeCommand exchangeCommand(String code, String clientId) {
        return new ExchangeAuthorizationCodeCommand("authorization_code", code, VERIFIER, clientId, REDIRECT_URI);
    }

    private String challenge() {
        return pkceService.deriveS256CodeChallenge(VERIFIER);
    }

    private static RegisteredOAuthClient client(String redirectUri) {
        return new RegisteredOAuthClient(CLIENT_ID, PARTICIPANT_ID, Set.of(redirectUri));
    }

    private static OAuthClientRegistry registry(RegisteredOAuthClient... clients) {
        Map<String, RegisteredOAuthClient> byId = Set.of(clients).stream()
                .collect(Collectors.toMap(RegisteredOAuthClient::clientId, Function.identity()));
        return clientId -> Optional.ofNullable(clientId).map(byId::get);
    }

    /**
     * The service reports the OAuth error; the HTTP status of each error is the web adapter's mapping
     * ({@code OAuthExceptionHandlerTest}).
     */
    private static void assertOAuthError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, OAuthError error) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(OAuthGrantException.class,
                        exception -> assertThat(exception.getError()).isEqualTo(error));
    }

    private static byte[] sha256(byte[] payload) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(payload);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static final class InMemoryAuthorizationCodeStoreStub implements AuthorizationCodeStore {
        private final Map<String, AuthorizationCodeGrant> store = new ConcurrentHashMap<>();

        @Override
        public AuthorizationCodeGrant save(AuthorizationCodeGrant grant) {
            store.put(grant.getCode(), grant);
            return grant;
        }

        @Override
        public Optional<AuthorizationCodeGrant> findByCode(String code) {
            return Optional.ofNullable(store.get(code));
        }

        @Override
        public Optional<AuthorizationCodeGrant> findByCodeForUpdate(String code) {
            return findByCode(code);
        }

        boolean isEmpty() {
            return store.isEmpty();
        }
    }
}
