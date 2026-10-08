package com.bank.parity.scenario;

import java.util.List;
import java.util.Set;

/**
 * @param alignmentRow stable row id in enterprise-architecture docs/alignment/monolith-to-repo-alignment.csv
 */
public record Scenario(String id, String context, String title, Set<String> tags, List<Step> steps,
                       String alignmentRow) {

    public Scenario {
        tags = tags == null ? Set.of() : Set.copyOf(tags);
        steps = List.copyOf(steps);
    }

    public Scenario(String id, String context, String title, Set<String> tags, List<Step> steps) {
        this(id, context, title, tags, steps, null);
    }
}
