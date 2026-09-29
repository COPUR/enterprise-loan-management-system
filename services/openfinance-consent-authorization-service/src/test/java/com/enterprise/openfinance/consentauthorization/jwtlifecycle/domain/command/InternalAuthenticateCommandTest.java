package com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.command;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class InternalAuthenticateCommandTest {

    @Test
    void acceptsUsernameAndPassword() {
        assertThatCode(() -> new InternalAuthenticateCommand("internal-client", "credential"))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingOrBlankCredentials() {
        for (String missing : new String[] {null, " "}) {
            assertThatThrownBy(() -> new InternalAuthenticateCommand(missing, "credential"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("username is required");
            assertThatThrownBy(() -> new InternalAuthenticateCommand("internal-client", missing))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("password is required");
        }
    }
}
