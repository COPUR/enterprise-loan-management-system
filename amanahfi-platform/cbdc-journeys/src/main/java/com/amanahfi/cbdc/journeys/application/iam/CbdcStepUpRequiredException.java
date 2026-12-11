package com.amanahfi.cbdc.journeys.application.iam;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessDecision;

import java.util.List;
import java.util.Set;

/** RFC 9470 step-up: the caller must re-authenticate with one of the required acr values. */
public class CbdcStepUpRequiredException extends CbdcAccessDeniedException {

    private final List<String> requiredAcrValues;

    public CbdcStepUpRequiredException(String message, Set<String> requiredAcrValues) {
        super(401, CbdcAccessDecision.STEP_UP_CODE, message);
        this.requiredAcrValues = requiredAcrValues.stream().sorted().toList();
    }

    public List<String> requiredAcrValues() {
        return requiredAcrValues;
    }
}
