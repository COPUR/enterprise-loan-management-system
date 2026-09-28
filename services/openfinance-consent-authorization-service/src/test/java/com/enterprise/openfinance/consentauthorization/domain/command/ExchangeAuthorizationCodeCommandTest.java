package com.enterprise.openfinance.consentauthorization.domain.command;

import com.enterprise.openfinance.consentauthorization.domain.exception.InvalidAuthorizationGrantException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class ExchangeAuthorizationCodeCommandTest {

    private static final String CODE = "Q2hhbmdlZC1ieS10aGUtdGVzdC1zdWl0ZS1mb3ItY29kZQ";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String REDIRECT_URI = "https://tpp.example/callback";

    @Test
    void shouldCreateCommandWhenRequiredFieldsExist() {
        assertThatCode(() -> command(CODE, VERIFIER))
                .doesNotThrowAnyException();
        assertThatCode(() -> command("c".repeat(128), "v.-_~".repeat(25) + "abc"))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldRejectMissingGrantType() {
        assertThatThrownBy(() -> new ExchangeAuthorizationCodeCommand(
                " ", CODE, VERIFIER, "client-app", REDIRECT_URI
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void missingVerifierIsAnInvalidRequestNotAnInvalidGrant() {
        assertThatThrownBy(() -> command(CODE, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .isNotInstanceOf(InvalidAuthorizationGrantException.class)
                .hasMessage("code_verifier is required");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "verifier",
            "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjX",
            "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk+",
            "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk=",
            "dBjftJeZ4CVP mB92K27uhbUJU1p1r_wW1gFWFOEjXk"})
    void rejectsMalformedVerifierAsInvalidGrant(String verifier) {
        assertThatThrownBy(() -> command(CODE, verifier))
                .isInstanceOf(InvalidAuthorizationGrantException.class)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("code_verifier is invalid");
    }

    @Test
    void rejectsVerifierLongerThan128AsInvalidGrant() {
        assertThatThrownBy(() -> command(CODE, "v".repeat(129)))
                .isInstanceOf(InvalidAuthorizationGrantException.class);
    }

    @Test
    void rejectsMalformedVerifierAndOversizeCode() {
        assertThatThrownBy(() -> command("c".repeat(129), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("code is malformed");
        assertThatThrownBy(() -> command("AUTH_CODE_1", VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("code is malformed");
        assertThatThrownBy(() -> command(CODE, "verifier"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsClientIdAndRedirectUriLikeTheAuthorizationRequest() {
        assertThatThrownBy(() -> new ExchangeAuthorizationCodeCommand(
                "authorization_code", CODE, VERIFIER, "c".repeat(121), REDIRECT_URI))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("client_id must be 1-120 visible ASCII characters");
        assertThatThrownBy(() -> new ExchangeAuthorizationCodeCommand(
                "authorization_code", CODE, VERIFIER, "client-app", "http://tpp.example/callback"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("redirect_uri must be an absolute https URI without a fragment");
    }

    private static ExchangeAuthorizationCodeCommand command(String code, String verifier) {
        return new ExchangeAuthorizationCodeCommand("authorization_code", code, verifier, "client-app", REDIRECT_URI);
    }
}
