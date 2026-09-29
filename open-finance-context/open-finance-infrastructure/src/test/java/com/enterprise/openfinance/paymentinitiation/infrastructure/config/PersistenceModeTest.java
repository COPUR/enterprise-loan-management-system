package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The one parser of open-finance.persistence.mode. Only an absent property is the sandbox
 * (MEMORY); a present value must name a mode, so an empty override can never turn a durable
 * deployment into an in-memory one (XD-08(5), XD-12, UAE-C18).
 */
@Tag("unit")
class PersistenceModeTest {

    @Test
    void absentPropertyIsTheSandboxMode() {
        assertThat(PersistenceMode.from(new MockEnvironment())).isEqualTo(PersistenceMode.MEMORY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "\t"})
    void presentButBlankPropertyFailsNamingTheKey(String blank) {
        MockEnvironment environment = new MockEnvironment().withProperty(PersistenceMode.PROPERTY, blank);

        assertThatThrownBy(() -> PersistenceMode.from(environment))
                .hasMessageContaining("open-finance.persistence.mode");
    }

    @Test
    void placeholderThatResolvesToEmptyFailsNamingTheKey() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(PersistenceMode.PROPERTY, "${OPF_TEST_UNSET_PERSISTENCE_MODE:}");

        assertThatThrownBy(() -> PersistenceMode.from(environment))
                .hasMessageContaining("open-finance.persistence.mode");
    }

    @ParameterizedTest
    @ValueSource(strings = {"postgres", "in-memory", "jpa,jdbc"})
    void unknownValueFailsNamingTheKey(String unknown) {
        MockEnvironment environment = new MockEnvironment().withProperty(PersistenceMode.PROPERTY, unknown);

        assertThatThrownBy(() -> PersistenceMode.from(environment))
                .hasMessageContaining("open-finance.persistence.mode");
    }

    @Test
    void modeNamesAreCaseInsensitiveAndTrimmed() {
        assertThat(PersistenceMode.from(new MockEnvironment().withProperty(PersistenceMode.PROPERTY, "memory")))
                .isEqualTo(PersistenceMode.MEMORY);
        assertThat(PersistenceMode.from(new MockEnvironment().withProperty(PersistenceMode.PROPERTY, "JDBC")))
                .isEqualTo(PersistenceMode.JDBC);
        assertThat(PersistenceMode.from(new MockEnvironment().withProperty(PersistenceMode.PROPERTY, " Jpa ")))
                .isEqualTo(PersistenceMode.JPA);
    }
}
