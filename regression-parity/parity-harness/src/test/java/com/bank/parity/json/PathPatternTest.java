package com.bank.parity.json;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PathPatternTest {

    @Test
    void exactPathMatchesOnlyItself() {
        PathPattern pattern = PathPattern.of("$.loan.status");

        assertThat(pattern.matches("$.loan.status")).isTrue();
        assertThat(pattern.matches("$.loan.statusReason")).isFalse();
        assertThat(pattern.matches("$.status")).isFalse();
    }

    @Test
    void wildcardIndexMatchesAnyArrayElement() {
        PathPattern pattern = PathPattern.of("$.installments[*].dueDate");

        assertThat(pattern.matches("$.installments[0].dueDate")).isTrue();
        assertThat(pattern.matches("$.installments[11].dueDate")).isTrue();
        assertThat(pattern.matches("$.installments.dueDate")).isFalse();
    }

    @Test
    void doubleStarMatchesAnyDepthIncludingNone() {
        PathPattern pattern = PathPattern.of("$.**.createdAt");

        assertThat(pattern.matches("$.createdAt")).isTrue();
        assertThat(pattern.matches("$.loan.createdAt")).isTrue();
        assertThat(pattern.matches("$.content[3].audit.createdAt")).isTrue();
        assertThat(pattern.matches("$.loan.createdAtUtc")).isFalse();
    }

    @Test
    void singleStarMatchesOneFieldName() {
        PathPattern pattern = PathPattern.of("$._links.*");

        assertThat(pattern.matches("$._links.self")).isTrue();
        assertThat(pattern.matches("$._links.self.href")).isFalse();
    }

    @Test
    void prefixMatchCoversDescendants() {
        PathPattern pattern = PathPattern.of("$._links");

        assertThat(pattern.matchesOrIsAncestorOf("$._links.self.href")).isTrue();
        assertThat(pattern.matchesOrIsAncestorOf("$._linksX")).isFalse();
    }
}
