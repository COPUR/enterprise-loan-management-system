package com.bank.parity.classify;

import com.bank.parity.compare.DifferenceKind;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Set;

/**
 * An accepted (intentional) behaviour change, with what it applies to. Empty lists mean "any".
 * Status matchers accept an exact code ("403") or a family ("2xx").
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record IntentionalDifference(String id, String description, Match match) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Match(List<String> operations, List<String> tags, List<String> scenarios,
                        Set<DifferenceKind> kinds, List<String> paths,
                        String monolithStatus, String serviceStatus) {

        public Match {
            operations = operations == null ? List.of() : List.copyOf(operations);
            tags = tags == null ? List.of() : List.copyOf(tags);
            scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
            kinds = kinds == null ? Set.of() : Set.copyOf(kinds);
            paths = paths == null ? List.of() : List.copyOf(paths);
        }
    }
}
