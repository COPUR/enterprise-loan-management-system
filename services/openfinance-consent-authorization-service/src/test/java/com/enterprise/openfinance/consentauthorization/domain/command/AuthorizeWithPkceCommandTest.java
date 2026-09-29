package com.enterprise.openfinance.consentauthorization.domain.command;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class AuthorizeWithPkceCommandTest {

    private static final String CONSENT_ID = "CONSENT-0B8F5A3C-2D4E-4F6A-8B9C-1D2E3F4A5B6C";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private static final String REDIRECT_URI = "https://tpp.example/callback";

    @Test
    void shouldCreateCommandWhenRequiredFieldsExist() {
        assertThatCode(() -> command("client-app", REDIRECT_URI, "ReadAccounts", "state-1", CONSENT_ID, CHALLENGE))
                .doesNotThrowAnyException();
    }

    @Test
    void acceptsValuesAtTheLimitsAndAnAbsentOrEmptyState() {
        String longRedirect = REDIRECT_URI + "?q=" + "a".repeat(1000 - REDIRECT_URI.length() - 3);
        String longScope = "ReadAccounts ".repeat(77).substring(0, 1000);

        assertThatCode(() -> command("c".repeat(120), longRedirect, longScope, "s".repeat(1024), CONSENT_ID, CHALLENGE))
                .doesNotThrowAnyException();
        assertThatCode(() -> command("client-app", REDIRECT_URI, "ReadAccounts", null, CONSENT_ID, CHALLENGE))
                .doesNotThrowAnyException();
        assertThatCode(() -> command("client-app", REDIRECT_URI, "ReadAccounts", "", CONSENT_ID, CHALLENGE))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldRejectMissingResponseType() {
        assertThatThrownBy(() -> new AuthorizeWithPkceCommand(
                " ", "client-app", REDIRECT_URI, "ReadAccounts", "state-1", CONSENT_ID, CHALLENGE, "S256"
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingRequiredParameters() {
        assertRejected(() -> new AuthorizeWithPkceCommand(
                "code", null, REDIRECT_URI, "ReadAccounts", null, CONSENT_ID, CHALLENGE, "S256"), "client_id is required");
        assertRejected(() -> new AuthorizeWithPkceCommand(
                "code", "client-app", " ", "ReadAccounts", null, CONSENT_ID, CHALLENGE, "S256"), "redirect_uri is required");
        assertRejected(() -> new AuthorizeWithPkceCommand(
                "code", "client-app", REDIRECT_URI, "", null, CONSENT_ID, CHALLENGE, "S256"), "scope is required");
        assertRejected(() -> new AuthorizeWithPkceCommand(
                "code", "client-app", REDIRECT_URI, "ReadAccounts", null, null, CHALLENGE, "S256"), "consent_id is required");
        assertRejected(() -> new AuthorizeWithPkceCommand(
                "code", "client-app", REDIRECT_URI, "ReadAccounts", null, CONSENT_ID, " ", "S256"),
                "code_challenge is required");
        assertRejected(() -> new AuthorizeWithPkceCommand(
                "code", "client-app", REDIRECT_URI, "ReadAccounts", null, CONSENT_ID, CHALLENGE, null),
                "code_challenge_method is required");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-c",
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cMx",
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw+cM",
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-c=",
            "challenge"})
    void rejectsCodeChallengeNot43Base64UrlChars(String challenge) {
        assertRejected(() -> command("client-app", REDIRECT_URI, "ReadAccounts", null, CONSENT_ID, challenge),
                "code_challenge must be 43 base64url characters (S256)");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://tpp.example/callback",
            "https://tpp.example/callback#fragment",
            "/callback",
            "https:callback",
            "https://tpp.example/call back",
            "javascript:alert(1)"})
    void rejectsRedirectUriThatIsNotAnAbsoluteHttpsUriWithoutFragment(String redirectUri) {
        assertRejected(() -> command("client-app", redirectUri, "ReadAccounts", null, CONSENT_ID, CHALLENGE),
                "redirect_uri must be an absolute https URI without a fragment");
    }

    @Test
    void rejectsRedirectUriOver1000() {
        String tooLong = REDIRECT_URI + "?q=" + "a".repeat(1001 - REDIRECT_URI.length() - 3);

        assertRejected(() -> command("client-app", tooLong, "ReadAccounts", null, CONSENT_ID, CHALLENGE),
                "redirect_uri must be at most 1000 characters");
    }

    @Test
    void rejectsClientIdOver120OrWithSpaces() {
        for (String clientId : new String[] {"c".repeat(121), "client app", "clienté"}) {
            assertRejected(() -> command(clientId, REDIRECT_URI, "ReadAccounts", null, CONSENT_ID, CHALLENGE),
                    "client_id must be 1-120 visible ASCII characters");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CONSENT-1",
            "CONSENT-0b8f5a3c-2d4e-4f6a-8b9c-1d2e3f4a5b6c",
            "1' OR '1'='1",
            "CONSENT-0B8F5A3C-2D4E-4F6A-8B9C-1D2E3F4A5B6C-EXTRA"})
    void rejectsMalformedConsentId(String consentId) {
        assertRejected(() -> command("client-app", REDIRECT_URI, "ReadAccounts", null, consentId, CHALLENGE),
                "consent_id is malformed");
    }

    @Test
    void rejectsScopeOver1000OrWithInvalidToken() {
        String tooLong = "ReadAccounts ".repeat(77) + "Read";

        assertRejected(() -> command("client-app", REDIRECT_URI, tooLong, null, CONSENT_ID, CHALLENGE),
                "scope must be at most 1000 characters");
        for (String scope : new String[] {"Read\"Accounts", "Read\\Accounts", "s".repeat(81), "ReadAccountsé"}) {
            assertRejected(() -> command("client-app", REDIRECT_URI, scope, null, CONSENT_ID, CHALLENGE),
                    "scope tokens must be 1-80 RFC 6749 scope characters");
        }
    }

    @Test
    void rejectsStateOver1024OrWithControlCharacters() {
        for (String state : new String[] {"s".repeat(1025), "state\n1", "stäte"}) {
            assertRejected(() -> command("client-app", REDIRECT_URI, "ReadAccounts", state, CONSENT_ID, CHALLENGE),
                    "state must be at most 1024 visible ASCII characters");
        }
    }

    private static AuthorizeWithPkceCommand command(String clientId, String redirectUri, String scope, String state,
                                                    String consentId, String codeChallenge) {
        return new AuthorizeWithPkceCommand(
                "code", clientId, redirectUri, scope, state, consentId, codeChallenge, "S256");
    }

    private static void assertRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable command, String message) {
        assertThatThrownBy(command)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }
}
