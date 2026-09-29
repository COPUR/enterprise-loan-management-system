package com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InternalSystemSecretRecordTest {

    @Test
    void shouldExposeMetadataView() {
        InternalSystemSecretRecord record = new InternalSystemSecretRecord(
                "KEY",
                "ab****yz",
                "hash",
                "salt",
                "INTERNAL",
                2,
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-02-01T00:00:00Z")
        );

        InternalSystemSecretView view = record.toView();

        assertThat(view.secretKey()).isEqualTo("KEY");
        assertThat(view.maskedValue()).isEqualTo("ab****yz");
        assertThat(view.version()).isEqualTo(2);
    }

    @Test
    void shouldRejectInvalidFields() {
        assertThatThrownBy(() -> new InternalSystemSecretRecord(
                " ",
                "ab****yz",
                "hash",
                "salt",
                "INTERNAL",
                1,
                Instant.now(),
                Instant.now()
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new InternalSystemSecretRecord(
                "KEY",
                "ab****yz",
                "hash",
                "salt",
                "INTERNAL",
                0,
                Instant.now(),
                Instant.now()
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsEachMissingOrBlankValueAndMissingTimestamps() {
        Instant now = Instant.parse("2026-02-11T10:00:00Z");
        for (String missing : new String[] {null, " "}) {
            assertThatThrownBy(() -> secret(missing, "ab****yz", "hash", "salt", "INTERNAL", now, now))
                    .hasMessage("Secret key is required");
            assertThatThrownBy(() -> secret("KEY", missing, "hash", "salt", "INTERNAL", now, now))
                    .hasMessage("Masked value is required");
            assertThatThrownBy(() -> secret("KEY", "ab****yz", missing, "salt", "INTERNAL", now, now))
                    .hasMessage("Secret hash is required");
            assertThatThrownBy(() -> secret("KEY", "ab****yz", "hash", missing, "INTERNAL", now, now))
                    .hasMessage("Hash salt is required");
            assertThatThrownBy(() -> secret("KEY", "ab****yz", "hash", "salt", missing, now, now))
                    .hasMessage("Classification is required");
        }
        assertThatThrownBy(() -> secret("KEY", "ab****yz", "hash", "salt", "INTERNAL", null, now))
                .hasMessage("Timestamps are required");
        assertThatThrownBy(() -> secret("KEY", "ab****yz", "hash", "salt", "INTERNAL", now, null))
                .hasMessage("Timestamps are required");
    }

    private static InternalSystemSecretRecord secret(String key, String masked, String hash, String salt,
                                                     String classification, Instant createdAt, Instant updatedAt) {
        return new InternalSystemSecretRecord(key, masked, hash, salt, classification, 1, createdAt, updatedAt);
    }
}
