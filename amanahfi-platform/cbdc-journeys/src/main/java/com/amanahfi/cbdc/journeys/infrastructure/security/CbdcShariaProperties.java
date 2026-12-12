package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashSet;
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
        if (prohibitedMccs == null || prohibitedMccs.isEmpty()) {
            throw new IllegalArgumentException("amanahfi.cbdc.journeys.sharia.prohibited-mccs must be non-empty");
        }
        this.prohibitedMccs = prohibitedMccs.stream()
                .map(s -> s.trim().toUpperCase())
                .filter(s -> !s.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public Set<String> getProhibitedPurposes() {
        return prohibitedPurposes;
    }

    public void setProhibitedPurposes(Set<String> prohibitedPurposes) {
        if (prohibitedPurposes == null || prohibitedPurposes.isEmpty()) {
            throw new IllegalArgumentException("amanahfi.cbdc.journeys.sharia.prohibited-purposes must be non-empty");
        }
        this.prohibitedPurposes = prohibitedPurposes.stream()
                .map(s -> s.trim().toUpperCase())
                .filter(s -> !s.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
