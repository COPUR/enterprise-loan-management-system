package com.bank.parity.run;

import com.bank.parity.classify.Classified;
import com.bank.parity.classify.Verdict;

import java.util.List;

public record StepResult(String stepId, String operation, int monolithStatus, int serviceStatus,
                         List<Classified> differences, Verdict verdict) {

    public StepResult {
        differences = List.copyOf(differences);
    }
}
