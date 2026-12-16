package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Twelve-Factor configuration for CB-15 Sharia board compliance rules and prohibited MCC/purpose codes.
 */
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.sharia")
public class CbdcShariaProperties {

    private String boardRuleId = "SSB-UAE-RES-2026-01";
    private Set<String> prohibitedMccs = Set.of("7995", "5921", "6012");
    private Set<String> prohibitedPurposes = Set.of("RIBA_INTEREST", "CONVENTIONAL_INTEREST", "GAMBLING", "SPECULATIVE_DERIVATIVE");

    public String getBoardRuleId() {
        return boardRuleId;
    }

    public void setBoardRuleId(String boardRuleId) {
        if (boardRuleId == null || boardRuleId.isBlank()) {
            throw new IllegalArgumentException("amanahfi.cbdc.journeys.sharia.board-rule-id must be non-blank");
        }
        this.boardRuleId = boardRuleId.trim();
    }

    public Set<String> getProhibitedMccs() {
        return prohibitedMccs;
    }

    public void setProhibitedMccs(Set<String> prohibitedMccs) {
        this.prohibitedMccs = normalizeNonEmpty(prohibitedMccs, "amanahfi.cbdc.journeys.sharia.prohibited-mccs");
    }

    public Set<String> getProhibitedPurposes() {
        return prohibitedPurposes;
    }

    public void setProhibitedPurposes(Set<String> prohibitedPurposes) {
        this.prohibitedPurposes = normalizeNonEmpty(
                prohibitedPurposes, "amanahfi.cbdc.journeys.sharia.prohibited-purposes");
    }

    private static Set<String> normalizeNonEmpty(Set<String> raw, String propertyName) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException(propertyName + " must be non-empty");
        }
        Set<String> normalized = raw.stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toUpperCase())
                .filter(s -> !s.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(propertyName + " must be non-empty");
        }
        return Set.copyOf(normalized);
    }
}
