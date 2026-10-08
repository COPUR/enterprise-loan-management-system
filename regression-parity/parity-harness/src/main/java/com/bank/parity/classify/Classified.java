package com.bank.parity.classify;

import com.bank.parity.compare.Difference;

/** A difference with its verdict and, when accepted, the id of the rule that accepted it. */
public record Classified(Difference difference, Verdict verdict, String ruleId) {
}
