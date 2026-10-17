package com.bank.parity.run;

/**
 * What a scenario compared beyond HTTP responses (ADR-029 section 2.3; design section 4): domain events and
 * stored state. A facet is COMPARED only when the scenario compared it on every step it applies to; NOT_COMPARED
 * carries the reason the report prints; NOT_APPLICABLE is for a read-only scenario (migrated reads, GET-only),
 * whose state cannot change.
 */
public record Coverage(Facet events, Facet state) {

    public enum Status { COMPARED, NOT_COMPARED, NOT_APPLICABLE }

    /** @param basis what was compared ({@code registered}, {@code published}, {@code monolith emits none}, read-back) */
    public record Facet(Status status, String basis, String reason) {

        public static Facet compared(String basis) {
            return new Facet(Status.COMPARED, basis, null);
        }

        public static Facet notCompared(String reason) {
            return new Facet(Status.NOT_COMPARED, null, reason);
        }

        public static Facet notApplicable(String reason) {
            return new Facet(Status.NOT_APPLICABLE, null, reason);
        }

        public boolean compared() {
            return status == Status.COMPARED;
        }

        /** One line for the report: {@code compared (registered)} or {@code not compared (oracle recorder off)}. */
        public String describe() {
            return switch (status) {
                case COMPARED -> "compared" + (basis == null ? "" : " (" + basis + ")");
                case NOT_COMPARED -> "not compared" + (reason == null ? "" : " (" + reason + ")");
                case NOT_APPLICABLE -> "not applicable" + (reason == null ? "" : " (" + reason + ")");
            };
        }
    }

    public static final String EVENTS = "domain events";
    public static final String STATE = "stored state";
    public static final String STATE_BASIS = "API-visible read-back after each money-moving command";

    /** A result that compared responses only: neither facet was configured. */
    public static Coverage responseOnly() {
        return new Coverage(Facet.notCompared("no event source"), Facet.notCompared("no state.yaml read-back table"));
    }

    public Coverage withEvents(Facet facet) {
        return new Coverage(facet, state);
    }

    public Coverage withState(Facet facet) {
        return new Coverage(events, facet);
    }
}
