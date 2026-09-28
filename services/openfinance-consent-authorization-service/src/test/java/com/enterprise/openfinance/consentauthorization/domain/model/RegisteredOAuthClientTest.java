package com.enterprise.openfinance.consentauthorization.domain.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class RegisteredOAuthClientTest {

    private static final String REGISTERED = "https://tpp.example/callback";

    @Test
    void allowsOnlyTheExactlyRegisteredRedirectUri() {
        RegisteredOAuthClient client = new RegisteredOAuthClient("mobile-app", "TPP-01", Set.of(REGISTERED));

        assertThat(client.allowsRedirectUri(REGISTERED)).isTrue();
        assertThat(client.allowsRedirectUri("https://tpp.example/callback/")).isFalse();
        assertThat(client.allowsRedirectUri("https://TPP.example/callback")).isFalse();
        assertThat(client.allowsRedirectUri("https://tpp.example/callback?x=1")).isFalse();
        assertThat(client.allowsRedirectUri("https://evil.example/callback")).isFalse();
        assertThat(client.allowsRedirectUri(null)).isFalse();
    }

    @Test
    void keepsAnImmutableCopyOfTheRedirectUris() {
        Set<String> redirectUris = new HashSet<>(Set.of(REGISTERED));
        RegisteredOAuthClient client = new RegisteredOAuthClient("mobile-app", "TPP-01", redirectUris);

        redirectUris.add("https://evil.example/callback");

        assertThat(client.allowsRedirectUri("https://evil.example/callback")).isFalse();
        assertThatThrownBy(() -> client.redirectUris().add("https://evil.example/callback"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void requiresClientIdParticipantIdAndRedirectUris() {
        assertThatThrownBy(() -> new RegisteredOAuthClient(" ", "TPP-01", Set.of(REGISTERED)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("clientId");
        assertThatThrownBy(() -> new RegisteredOAuthClient("mobile-app", null, Set.of(REGISTERED)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("participantId");
        assertThatThrownBy(() -> new RegisteredOAuthClient("mobile-app", "TPP-01", Set.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("redirect URI");
        assertThatThrownBy(() -> new RegisteredOAuthClient("mobile-app", "TPP-01", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("redirect URI");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/callback", "tpp.example/callback", "https://tpp.example/callback#fragment",
            "https://tpp.example/call back", " "})
    void rejectsRelativeFragmentOrMalformedRedirectUris(String redirectUri) {
        assertThatThrownBy(() -> new RegisteredOAuthClient("mobile-app", "TPP-01", Set.of(redirectUri)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("redirect URI");
    }
}
