package com.enterprise.openfinance.connect;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** The allowlist exactness check is only as good as this expansion. */
class FiniteRegexTest {

    @Test
    void expandsAlternationsOptionalGroupsAndAnchors() {
        assertThat(FiniteRegex.language("^OPF_(CONSENT_)?DB_(HOST|SSL_ROOT_CERT)$|^OPF_PII_HASH_SALT$"))
                .containsExactlyInAnyOrder(
                        "OPF_DB_HOST", "OPF_DB_SSL_ROOT_CERT",
                        "OPF_CONSENT_DB_HOST", "OPF_CONSENT_DB_SSL_ROOT_CERT",
                        "OPF_PII_HASH_SALT");
        assertThat(FiniteRegex.language("(?:A|B)C?")).containsExactlyInAnyOrder("A", "AC", "B", "BC");
    }

    @ParameterizedTest
    @ValueSource(strings = {"^OPF_.*$", "^OPF_[A-Z]+$", "OPF_DB_\\w", "OPF_(DB", "OPF_DB)", "A+", "A{2}"})
    void rejectsPatternsThatAreNotFiniteLiteralLists(String pattern) {
        assertThatIllegalArgumentException().isThrownBy(() -> FiniteRegex.language(pattern));
    }
}
