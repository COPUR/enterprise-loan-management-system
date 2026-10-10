package com.bank.parity.classify;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Set;

/** @param serviceBody the service's response body, or null; a STATUS rule's pinned values are checked against it */
public record DifferenceContext(String scenarioId, Set<String> tags, String operation, String stepId,
                                JsonNode serviceBody) {

    public DifferenceContext(String scenarioId, Set<String> tags, String operation, String stepId) {
        this(scenarioId, tags, operation, stepId, null);
    }

    public DifferenceContext(String scenarioId, Set<String> tags, String operation) {
        this(scenarioId, tags, operation, null, null);
    }
}
