package com.enterprise.openfinance.paymentinitiation.domain.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyScopeTest {

    @Test
    void shouldEncodeTheTppBoundarySoAmbiguousColonSplitsStayDistinct() {
        IdempotencyScope colonInTpp = new IdempotencyScope("a:b", "c");
        IdempotencyScope colonInKey = new IdempotencyScope("a", "b:c");

        assertThat(colonInTpp.canonicalKey()).isEqualTo("3:a:b:c");
        assertThat(colonInKey.canonicalKey()).isEqualTo("1:a:b:c");
        assertThat(colonInTpp.canonicalKey()).isNotEqualTo(colonInKey.canonicalKey());
        assertThat(colonInTpp.sha256Hex()).isNotEqualTo(colonInKey.sha256Hex());
    }

    @Test
    void shouldPinTheCanonicalEncodingSharedByLocksCacheKeysAndReservations() {
        IdempotencyScope scope = new IdempotencyScope("TPP-1", "KEY-1");

        assertThat(scope.canonicalKey()).isEqualTo("5:TPP-1:KEY-1");
        assertThat(scope.sha256Hex())
                .isEqualTo("972c60a51628b019754430d0f921fc3088881c3e3e48912e0542a5de8daee8b2");
    }

    @Test
    void shouldTrimLikeThePaymentAggregate() {
        IdempotencyScope padded = new IdempotencyScope("  TPP-1 ", " KEY-1\t");

        assertThat(padded).isEqualTo(new IdempotencyScope("TPP-1", "KEY-1"));
        assertThat(padded.tppId()).isEqualTo("TPP-1");
        assertThat(padded.idempotencyKey()).isEqualTo("KEY-1");
        assertThat(padded.canonicalKey()).isEqualTo("5:TPP-1:KEY-1");
    }

    @Test
    void shouldRejectMissingScopeParts() {
        assertThatThrownBy(() -> new IdempotencyScope(null, "KEY-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("tppId is required");
        assertThatThrownBy(() -> new IdempotencyScope(" ", "KEY-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("tppId is required");
        assertThatThrownBy(() -> new IdempotencyScope("TPP-1", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("idempotencyKey is required");
        assertThatThrownBy(() -> new IdempotencyScope("TPP-1", "\t"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("idempotencyKey is required");
    }
}
