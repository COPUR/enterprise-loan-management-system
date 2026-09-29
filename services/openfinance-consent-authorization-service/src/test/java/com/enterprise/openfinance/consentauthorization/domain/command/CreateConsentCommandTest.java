package com.enterprise.openfinance.consentauthorization.domain.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreateConsentCommandTest {

    private static final Instant EXPIRES_AT = Instant.parse("2026-12-31T00:00:00Z");

    @Test
    void shouldCreateCommandWhenAllFieldsAreValid() {
        assertThatCode(() -> new CreateConsentCommand(
                "CUST-1",
                "TPP-1",
                Set.of("ReadAccounts"),
                "Personal financial management",
                EXPIRES_AT
        )).doesNotThrowAnyException();
    }

    @Test
    void acceptsValuesAtTheColumnLimits() {
        assertThatCode(() -> new CreateConsentCommand(
                "C" + "u".repeat(119),
                " " + "T" + "p".repeat(119) + " ",
                scopes(32),
                "  " + "p".repeat(500) + "  ",
                EXPIRES_AT
        )).doesNotThrowAnyException();
    }

    @Test
    void rejectsCustomerIdLongerThan120() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "C" + "u".repeat(120),
                "TPP-1",
                Set.of("ReadAccounts"),
                "PFM",
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("customerId must be 1-120 characters from [A-Za-z0-9._:@-]");
    }

    @Test
    void rejectsParticipantIdLongerThan120() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "CUST-1",
                "T" + "p".repeat(120),
                Set.of("ReadAccounts"),
                "PFM",
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("participantId must be 1-120 characters from [A-Za-z0-9._:@-]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1' OR '1'='1", "CUST;DROP", "CUST 1", "-CUST", "CUST%27", "C\u00DCST"})
    void rejectsIdentifierWithSqlMetacharacters(String identifier) {
        assertThatThrownBy(() -> new CreateConsentCommand(identifier, "TPP-1", Set.of("ReadAccounts"), "PFM", EXPIRES_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .message()
                .doesNotContain(identifier);
        assertThatThrownBy(() -> new CreateConsentCommand("CUST-1", identifier, Set.of("ReadAccounts"), "PFM", EXPIRES_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .message()
                .doesNotContain(identifier);
    }

    @Test
    void rejectsPurposeLongerThan500() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "CUST-1",
                "TPP-1",
                Set.of("ReadAccounts"),
                "p".repeat(501),
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("purpose must be at most 500 characters");
    }

    @Test
    void rejectsMoreThan32Scopes() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "CUST-1",
                "TPP-1",
                scopes(33),
                "PFM",
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("at most 32 scopes are allowed");
    }

    @Test
    void rejectsBlankOrOversizedScope() {
        Set<String> withNull = new HashSet<>();
        withNull.add(null);
        for (Set<String> invalid : java.util.List.of(Set.of("s".repeat(81)), Set.of(" "), withNull)) {
            assertThatThrownBy(() -> new CreateConsentCommand("CUST-1", "TPP-1", invalid, "PFM", EXPIRES_AT))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("each scope must be 1-80 characters");
        }
    }

    @Test
    void shouldRejectBlankCustomerId() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                " ",
                "TPP-1",
                Set.of("ReadAccounts"),
                "PFM",
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("customerId is required");
    }

    @Test
    void shouldRejectBlankParticipantId() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "CUST-1",
                "\n",
                Set.of("ReadAccounts"),
                "PFM",
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("participantId is required");
    }

    @Test
    void shouldRejectEmptyScopes() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "CUST-1",
                "TPP-1",
                Set.of(),
                "PFM",
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("at least one scope is required");
    }

    @Test
    void shouldRejectBlankPurpose() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "CUST-1",
                "TPP-1",
                Set.of("ReadAccounts"),
                " ",
                EXPIRES_AT
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("purpose is required");
    }

    @Test
    void shouldRejectNullExpiry() {
        assertThatThrownBy(() -> new CreateConsentCommand(
                "CUST-1",
                "TPP-1",
                Set.of("ReadAccounts"),
                "PFM",
                null
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("expiresAt is required");
    }

    private static Set<String> scopes(int count) {
        Set<String> scopes = new LinkedHashSet<>();
        IntStream.range(0, count).forEach(index -> scopes.add("S" + index + "x".repeat(70)));
        return scopes;
    }
}
