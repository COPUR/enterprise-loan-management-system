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
    ADDED_IN_SERVICE
}
