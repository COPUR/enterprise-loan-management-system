package com.bank.parity.classify;

/** Ordered from best to worst; a scenario takes the worst verdict of its steps. */
public enum Verdict {
    MATCH,
    INTENTIONAL,
    NOT_RUNNABLE,
    ADDITIVE,
    REGRESSION,
    ORACLE_MISMATCH,
    ERROR;

    public Verdict worst(Verdict other) {
        return other.ordinal() > ordinal() ? other : this;
    }

    /** Differences nobody accepted: fail the gate (ADR-029: every difference must be accepted). */
    public boolean failsGate() {
        return this == ADDITIVE || this == REGRESSION || this == ORACLE_MISMATCH || this == ERROR;
    }
}
