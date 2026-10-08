package com.bank.parity.run;

import com.bank.parity.classify.Verdict;

import java.util.List;

public record ScenarioResult(String scenarioId, String context, String title, String alignmentRow, Verdict verdict,
                             List<StepResult> steps, String note) {

    public ScenarioResult {
        steps = List.copyOf(steps);
    }
}
