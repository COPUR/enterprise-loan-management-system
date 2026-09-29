package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.nimbusds.jose.JWSAlgorithm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DpopProofAlgorithmsTest {

    @Test
    void fapiDefaultPermitsOnlyPs256AndEs256AndAdvertisesThemInOrder() {
        DpopProofAlgorithms algorithms = DpopProofAlgorithms.of(List.of("PS256", " ES256 "));

        assertThat(algorithms.challengeValue()).isEqualTo("PS256 ES256");
        assertThat(algorithms.permits(JWSAlgorithm.PS256)).isTrue();
        assertThat(algorithms.permits(JWSAlgorithm.ES256)).isTrue();
        assertThat(algorithms.permits(JWSAlgorithm.RS256)).isFalse();
        assertThat(algorithms.permits(JWSAlgorithm.ES256K)).isFalse();
        assertThat(algorithms.permits(null)).isFalse();
    }

    @Test
    void aMigrationOverrideMayNameOtherRsaOrEcAlgorithms() {
        DpopProofAlgorithms algorithms = DpopProofAlgorithms.of(List.of("ES256", "PS256", "RS256", "ES256"));

        assertThat(algorithms.challengeValue()).isEqualTo("ES256 PS256 RS256");
        assertThat(algorithms.permits(JWSAlgorithm.RS256)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"HS256", "none", "EdDSA", "Ed25519", "UNKNOWN", "", "${OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS}"})
    void failsStartupOnAnAlgorithmSpringCannotVerifyForProofs(String algorithm) {
        assertThatThrownBy(() -> DpopProofAlgorithms.of(List.of("PS256", algorithm)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dpop-proof-algorithms")
                .hasMessageContaining("unsupported algorithm");
    }

    @Test
    void failsStartupWithoutAnyAlgorithm() {
        assertThatThrownBy(() -> DpopProofAlgorithms.of(List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least one algorithm");
        assertThatThrownBy(() -> DpopProofAlgorithms.of(null))
                .isInstanceOf(IllegalStateException.class);
    }
}
