package com.bank.parity.scenario;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @param alignmentRow stable row id in enterprise-architecture docs/alignment/monolith-to-repo-alignment.csv
 * @param migrated     the projection spec of a migrated read (section 1.4); null for a behaviour scenario. The
 *                     catalog loads it with no steps; {@code MigratedScenarioExpander} writes the steps per key
 * @param derived      path to the match-less rule documenting a value the monolith never stored; the runner records
 *                     each as a DERIVED difference accepted by that rule, so the cut-over gate sees it
 * @param expectServiceEvents the neutral event names the services side must write over the whole scenario (every
 *                     step's window and the settled scenario-end window), each with its exact count: for an event
 *                     a scheduled processor writes once per scenario in whichever window its tick lands. Checked
 *                     at the {@code ~end} step once every step was played; any other count is
 *                     {@code SERVICE_EVENT_EXPECTED}, a REGRESSION no rule accepts
 */
public record Scenario(String id, String context, String title, Set<String> tags, List<Step> steps,
                       String alignmentRow, MigratedSpec migrated, Map<String, String> derived,
                       Map<String, Integer> expectServiceEvents) {

    public Scenario {
        tags = tags == null ? Set.of() : Set.copyOf(tags);
        steps = List.copyOf(steps);
        derived = derived == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(derived));
        expectServiceEvents = expectServiceEvents == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(expectServiceEvents));
        expectServiceEvents.forEach((name, count) -> {
            if (name == null || name.isBlank() || count == null || count < 0) {
                throw new IllegalArgumentException("scenario " + id + ": expectServiceEvents maps an event name to a count >= 0, not "
                        + name + ": " + count);
            }
        });
    }

    public Scenario(String id, String context, String title, Set<String> tags, List<Step> steps,
                    String alignmentRow, MigratedSpec migrated, Map<String, String> derived) {
        this(id, context, title, tags, steps, alignmentRow, migrated, derived, null);
    }

    public Scenario(String id, String context, String title, Set<String> tags, List<Step> steps, String alignmentRow) {
        this(id, context, title, tags, steps, alignmentRow, null, null);
    }

    public Scenario(String id, String context, String title, Set<String> tags, List<Step> steps) {
        this(id, context, title, tags, steps, null, null, null);
    }

    public boolean isMigrated() {
        return migrated != null;
    }

    /** The same scenario with concrete steps (a migrated read after expansion). */
    public Scenario withSteps(List<Step> expanded) {
        return new Scenario(id, context, title, tags, expanded, alignmentRow, migrated, derived, expectServiceEvents);
    }

    /** The same scenario expecting the services side to write exactly these events over all its windows. */
    public Scenario withExpectServiceEvents(Map<String, Integer> expected) {
        return new Scenario(id, context, title, tags, steps, alignmentRow, migrated, derived, expected);
    }
}
