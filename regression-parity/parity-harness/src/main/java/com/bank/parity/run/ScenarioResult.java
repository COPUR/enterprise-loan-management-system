package com.bank.parity.run;

import com.bank.parity.classify.Verdict;

import java.util.List;

/**
 * @param coverage what this scenario compared beyond responses (events, stored state)
 * @param migrated the legacy snapshot and sample behind a migrated read (LP-02, CR-02); null otherwise
 */
public record ScenarioResult(String scenarioId, String context, String title, String alignmentRow, Verdict verdict,
                             List<StepResult> steps, String note, Coverage coverage, MigratedRun migrated) {

    public ScenarioResult {
        steps = List.copyOf(steps);
        coverage = coverage == null ? Coverage.responseOnly() : coverage;
    }

    public ScenarioResult(String scenarioId, String context, String title, String alignmentRow, Verdict verdict,
                          List<StepResult> steps, String note) {
        this(scenarioId, context, title, alignmentRow, verdict, steps, note, null, null);
    }

    public ScenarioResult(String scenarioId, String context, String title, String alignmentRow, Verdict verdict,
                          List<StepResult> steps, String note, Coverage coverage) {
        this(scenarioId, context, title, alignmentRow, verdict, steps, note, coverage, null);
    }

    public ScenarioResult withMigrated(MigratedRun info) {
        return new ScenarioResult(scenarioId, context, title, alignmentRow, verdict, steps, note, coverage, info);
    }

    public ScenarioResult withCoverage(Coverage replacement) {
        return new ScenarioResult(scenarioId, context, title, alignmentRow, verdict, steps, note, replacement, migrated);
    }
}
