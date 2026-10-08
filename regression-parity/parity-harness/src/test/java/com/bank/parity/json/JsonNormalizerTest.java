package com.bank.parity.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JsonNormalizerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode json(String raw) throws Exception {
        return mapper.readTree(raw);
    }

    @Test
    void dropsIgnoredPathsAtAnyDepth() throws Exception {
        JsonNormalizer normalizer = new JsonNormalizer(List.of("$.**.createdAt", "$._links"), Map.of());

        JsonNode result = normalizer.normalize(json("""
                {"loanId":"L1","createdAt":"2026-01-01T00:00:00Z","_links":{"self":{"href":"x"}},
                 "installments":[{"n":1,"createdAt":"t"}]}
                """));

        assertThat(result).isEqualTo(normalizer.normalize(json("""
                {"loanId":"L1","installments":[{"n":1}]}
                """)));
    }

    @Test
    void moneyIsComparedExactlyIncludingScale() throws Exception {
        JsonNormalizer normalizer = new JsonNormalizer(List.of(), Map.of());

        JsonNode twoDecimals = normalizer.normalize(decimals("{\"amount\":100.00}"));
        JsonNode sameAgain = normalizer.normalize(decimals("{\"amount\":100.00}"));
        JsonNode integer = normalizer.normalize(decimals("{\"amount\":100}"));
        JsonNode oneDecimal = normalizer.normalize(decimals("{\"amount\":100.0}"));

        assertThat(twoDecimals.toString()).isEqualTo(sameAgain.toString()).isEqualTo("{\"amount\":100.00}");
        assertThat(integer.toString()).isEqualTo("{\"amount\":100}");
        assertThat(oneDecimal.toString()).isEqualTo("{\"amount\":100.0}");
    }

    private static JsonNode decimals(String raw) throws Exception {
        return com.fasterxml.jackson.databind.json.JsonMapper.builder()
                .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .disable(com.fasterxml.jackson.databind.cfg.JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
                .build().readTree(raw);
    }

    @Test
    void numericStringsStayStrings() throws Exception {
        JsonNormalizer normalizer = new JsonNormalizer(List.of(), Map.of());

        JsonNode result = normalizer.normalize(json("{\"amount\":\"100.00\"}"));

        assertThat(result.get("amount").isTextual()).isTrue();
    }

    @Test
    void replacesCapturedValuesWithSymbolicNames() throws Exception {
        JsonNormalizer normalizer = new JsonNormalizer(List.of(),
                Map.of("loanId", "LOAN-123", "customerId", "42"));

        JsonNode result = normalizer.normalize(json("""
                {"loanId":"LOAN-123","customerId":42,"note":"LOAN-123 approved","links":["/api/v1/loans/LOAN-123"]}
                """));

        assertThat(result).isEqualTo(json("""
                {"loanId":"${loanId}","customerId":"${customerId}","note":"${loanId} approved","links":["/api/v1/loans/${loanId}"]}
                """));
    }

    @Test
    void longerCapturedValuesAreSubstitutedFirst() throws Exception {
        JsonNormalizer normalizer = new JsonNormalizer(List.of(), Map.of("a", "12", "b", "123"));

        JsonNode result = normalizer.normalize(json("{\"x\":\"123\"}"));

        assertThat(result.get("x").asText()).isEqualTo("${b}");
    }

    @Test
    void maskedPathsKeepOnlyWhetherAValueIsPresent() throws Exception {
        JsonNormalizer normalizer = new JsonNormalizer(List.of(), List.of("$.**.completedAt", "$.assessmentId"), Map.of());

        JsonNode a = normalizer.normalize(json("{\"completedAt\":\"2026-10-08T07:00:00\",\"assessmentId\":\"RISK-1\",\"x\":{\"completedAt\":null}}"));
        JsonNode b = normalizer.normalize(json("{\"completedAt\":\"2026-10-08T07:00:09\",\"assessmentId\":\"RISK-2\",\"x\":{\"completedAt\":null}}"));

        assertThat(a).isEqualTo(b);
        assertThat(a.get("completedAt").asText()).isEqualTo("<present>");
        assertThat(a.get("x").get("completedAt").isNull()).isTrue();
    }

    @Test
    void nullAndMissingBodiesNormaliseToNullNode() {
        JsonNormalizer normalizer = new JsonNormalizer(List.of(), Map.of());

        assertThat(normalizer.normalize(null).isNull()).isTrue();
    }

    @Test
    void unorderedArraysAreSortedSoOrderDoesNotMatter() throws Exception {
        JsonNormalizer normalizer = new JsonNormalizer(List.of(), List.of(), List.of("$.scopes", "$.items[*].tags"), Map.of());

        assertThat(normalizer.normalize(json("{\"scopes\":[\"B\",\"A\"],\"items\":[{\"tags\":[2,1]}],\"order\":[2,1]}")))
                .isEqualTo(normalizer.normalize(json("{\"scopes\":[\"A\",\"B\"],\"items\":[{\"tags\":[1,2]}],\"order\":[2,1]}")));
        assertThat(normalizer.normalize(json("{\"order\":[2,1]}")))
                .isNotEqualTo(normalizer.normalize(json("{\"order\":[1,2]}")));
    }
}
