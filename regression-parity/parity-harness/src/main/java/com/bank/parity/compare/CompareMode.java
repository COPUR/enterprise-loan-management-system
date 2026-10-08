package com.bank.parity.compare;

public enum CompareMode {
    /** Exact status and normalised body. */
    STATUS_AND_BODY,
    /** Exact status only (error bodies differ by design between the monolith and the services). */
    STATUS_ONLY,
    /** Same status family (2xx, 4xx, 5xx) only. */
    STATUS_CLASS,
    /** Run the step for its side effects and captures, compare nothing. */
    NONE
}
