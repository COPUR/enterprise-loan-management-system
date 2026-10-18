package com.bank.parity.classify;

import com.bank.parity.compare.DifferenceKind;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An accepted (intentional) behaviour change (ADR-029 section 2.4): what it applies to, who owns it, the
 * decision that allows it and whether the Architecture Board approved it. {@code expires} (YYYY-MM-DD) dates an
 * interim acceptance, one waiting on a service fix or a pending decision; permanent changes carry none. Empty
 * match lists mean "any";
 * {@link DifferenceClassifier#load} refuses rules that are not pinned to scenarios, statuses and paths.
 */
public record IntentionalDifference(String id, String description, String owner, String decision,
                                    Approval approval, String expires, Match match) {

    /** A rule without governance fields, for tests and in-code registries that skip {@code load} validation. */
    public IntentionalDifference(String id, String description, Match match) {
        this(id, description, null, null, null, null, match);
    }

    /** A rule with no expiry: a permanent intended change. */
    public IntentionalDifference(String id, String description, String owner, String decision,
                                 Approval approval, Match match) {
        this(id, description, owner, decision, approval, null, match);
    }

    public boolean approved() {
        return approval != null && approval.state() == Approval.State.APPROVED;
    }

    /**
     * PROPOSED by the owning squad, PENDING_DECISION while the user decides, APPROVED by the Architecture
     * Board. Only approved rules let a cut-over run pass.
     */
    public record Approval(State state, String approvedBy, String approvedOn) {
        public enum State { PROPOSED, PENDING_DECISION, APPROVED }
    }

    /**
     * Status matchers accept an exact code ("403") or a family ("2xx"); the registry loader only allows exact
     * codes. {@code steps} are "SCENARIO/stepId". {@code serviceValues} maps a path pattern to the compact
     * JSON values the service may answer there; a difference at that path with any other value is not accepted.
     * A value starting with {@code re:} is a regular expression the whole compact value must match.
     * {@code stepValues} pins values per step ("SCENARIO/stepId" -> path -> values); when present, the rule
     * accepts only the listed steps. {@code amountAtScale} (0..4, the currency's minor unit) holds both sides of a
     * VALUE difference: it is accepted only when the monolith's and the service's values are plain decimals (JSON
     * strings or numbers) that are numerically equal and the service's carries exactly that many decimal places;
     * the loader allows it on rules whose kinds are VALUE only, and with it the paths need no serviceValues pin.
     * {@code monolithValues} (path -> values) and {@code monolithStepValues} ("SCENARIO/stepId" -> path -> values)
     * pin the monolith's side of a paired difference with the same exact-or-shape semantics as the service pins:
     * where a pin covers the path, the monolith's value must be one listed, and with monolithStepValues the rule
     * accepts only the listed steps, each at the paths its own entry (or monolithValues) pins. The loader allows
     * them on paired kinds only (VALUE, TYPE, MISSING_IN_SERVICE), at the rule's own paths and steps.
     */
    public record Match(List<String> operations, List<String> tags, List<String> scenarios, List<String> steps,
                        Set<DifferenceKind> kinds, List<String> paths,
                        String monolithStatus, String serviceStatus, Map<String, List<String>> serviceValues,
                        Map<String, Map<String, List<String>>> stepValues, Integer amountAtScale,
                        Map<String, List<String>> monolithValues,
                        Map<String, Map<String, List<String>>> monolithStepValues) {

        /** A match without a monolith-side pin. */
        public Match(List<String> operations, List<String> tags, List<String> scenarios, List<String> steps,
                     Set<DifferenceKind> kinds, List<String> paths, String monolithStatus, String serviceStatus,
                     Map<String, List<String>> serviceValues, Map<String, Map<String, List<String>>> stepValues,
                     Integer amountAtScale) {
            this(operations, tags, scenarios, steps, kinds, paths, monolithStatus, serviceStatus, serviceValues, stepValues,
                    amountAtScale, Map.of(), Map.of());
        }

        /** A match without an amount-at-scale pin. */
        public Match(List<String> operations, List<String> tags, List<String> scenarios, List<String> steps,
                     Set<DifferenceKind> kinds, List<String> paths, String monolithStatus, String serviceStatus,
                     Map<String, List<String>> serviceValues, Map<String, Map<String, List<String>>> stepValues) {
            this(operations, tags, scenarios, steps, kinds, paths, monolithStatus, serviceStatus, serviceValues, stepValues, null);
        }

        public Match {
            operations = operations == null ? List.of() : List.copyOf(operations);
            tags = tags == null ? List.of() : List.copyOf(tags);
            scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
            steps = steps == null ? List.of() : List.copyOf(steps);
            kinds = kinds == null ? Set.of() : Set.copyOf(kinds);
            paths = paths == null ? List.of() : List.copyOf(paths);
            serviceValues = serviceValues == null ? Map.of() : Map.copyOf(serviceValues);
            stepValues = stepValues == null ? Map.of() : Map.copyOf(stepValues);
            monolithValues = monolithValues == null ? Map.of() : Map.copyOf(monolithValues);
            monolithStepValues = monolithStepValues == null ? Map.of() : Map.copyOf(monolithStepValues);
        }

        public Match(List<String> operations, List<String> tags, List<String> scenarios, List<String> steps,
                     Set<DifferenceKind> kinds, List<String> paths, String monolithStatus, String serviceStatus,
                     Map<String, List<String>> serviceValues) {
            this(operations, tags, scenarios, steps, kinds, paths, monolithStatus, serviceStatus, serviceValues, Map.of());
        }

        public Match(List<String> operations, List<String> tags, List<String> scenarios,
                     Set<DifferenceKind> kinds, List<String> paths, String monolithStatus, String serviceStatus) {
            this(operations, tags, scenarios, List.of(), kinds, paths, monolithStatus, serviceStatus, Map.of(), Map.of());
        }
    }
}
