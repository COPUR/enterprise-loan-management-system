package com.bank.parity.classify;

import java.util.Set;

public record DifferenceContext(String scenarioId, Set<String> tags, String operation) {
}
