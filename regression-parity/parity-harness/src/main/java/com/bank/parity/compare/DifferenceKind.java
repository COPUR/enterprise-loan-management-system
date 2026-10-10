package com.bank.parity.compare;

public enum DifferenceKind {
    /** HTTP status differs. */
    STATUS,
    /** Same path, different scalar value. */
    VALUE,
    /** Same path, different JSON type (object vs number, ...). */
    TYPE,
    /** Present in the monolith response, absent from the service response. */
    MISSING_IN_SERVICE,
    /** Absent from the monolith response, present in the service response. */
    ADDED_IN_SERVICE,
    /**
     * The service answered a step differently from the earlier step it must answer exactly like ({@code sameAs}):
     * ADR-025 item 5 gives an unknown id and another TPP's id one fixed answer. No rule can accept it.
     */
    NOT_UNIFORM
}
