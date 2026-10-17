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
    NOT_UNIFORM,
    /**
     * A side's read-back after a 2xx money-moving command disagrees with that side's own command response on a
     * path both bodies share ({@code $state.<path>}, ADR-029 section 2.3 stored state). On the services side a
     * REGRESSION, on the monolith side ORACLE_MISMATCH; no rule can accept it.
     */
    STATE_NOT_PERSISTED,
    /**
     * A migrated-read field the monolith never stored, derived by the runbook mapping and cited by a match-less
     * registry rule ({@code $.status} from {@code is_paid}, ...). Recorded by the runner as INTENTIONAL under that
     * rule so {@code rulesUsed} and the cut-over gate see it; never produced by the comparator, never matched by
     * a rule.
     */
    DERIVED,
    /**
     * The services side wrote a different number of a neutral event than the step ({@code expectServiceEvents}) or
     * the scenario (over all its windows) said it must, reported at {@code $events.<name>} with the expected count
     * on the monolith side and the written count on the services side. Where the monolith emits nothing a missing
     * service event compares equal to nothing, so this is the only check that catches it: a REGRESSION no rule can
     * accept (review round 12, B1).
     */
    SERVICE_EVENT_EXPECTED
}
