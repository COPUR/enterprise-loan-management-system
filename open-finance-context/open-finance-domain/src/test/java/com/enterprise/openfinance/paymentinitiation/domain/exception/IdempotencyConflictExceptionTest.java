package com.enterprise.openfinance.paymentinitiation.domain.exception;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class IdempotencyConflictExceptionTest {

    @Test
    void shouldCarryTheStableConflictMessageWithAndWithoutCause() {
        IllegalStateException cause = new IllegalStateException("duplicate key value violates unique constraint");

        assertThat(new IdempotencyConflictException()).hasMessage("Idempotency conflict").hasNoCause();
        assertThat(new IdempotencyConflictException(cause)).hasMessage("Idempotency conflict").hasCause(cause);
    }

    @Test
    void shouldNotBeAnIllegalStateExceptionSoRepositoryTranslationLeavesItAlone() {
        assertThat(new IdempotencyConflictException())
                .isInstanceOf(RuntimeException.class)
                .isNotInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(IllegalArgumentException.class);
    }
}
