package com.bank.parity.compare;

/** One observed difference; values are compact JSON text (null when absent). */
public record Difference(String path, DifferenceKind kind, String monolithValue, String serviceValue) {
}
