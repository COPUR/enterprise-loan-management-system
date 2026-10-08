package com.bank.parity.compare;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseComparatorTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ResponseComparator comparator = new ResponseComparator();

    private JsonNode json(String raw) throws Exception {
        return mapper.readTree(raw);
    }

    @Test
    void identicalResponsesHaveNoDifferences() throws Exception {
        List<Difference> diffs = comparator.compare(
                201, json("{\"status\":\"PENDING\",\"amount\":100}"),
                201, json("{\"status\":\"PENDING\",\"amount\":100}"),
                CompareMode.STATUS_AND_BODY);

        assertThat(diffs).isEmpty();
    }

    @Test
    void reportsStatusMismatch() throws Exception {
        List<Difference> diffs = comparator.compare(
                200, json("{}"), 403, json("{}"), CompareMode.STATUS_AND_BODY);

        assertThat(diffs).containsExactly(new Difference("status", DifferenceKind.STATUS, "200", "403"));
    }

    @Test
    void bodiesAreNotComparedWhenStatusesDiffer() throws Exception {
        List<Difference> diffs = comparator.compare(
                200, json("{\"a\":1}"), 404, json("{\"error\":\"x\"}"), CompareMode.STATUS_AND_BODY);

        assertThat(diffs).extracting(Difference::kind).containsExactly(DifferenceKind.STATUS);
    }

    @Test
    void reportsMissingAddedAndChangedFields() throws Exception {
        List<Difference> diffs = comparator.compare(
                200, json("{\"status\":\"APPROVED\",\"rate\":0.05,\"term\":12}"),
                200, json("{\"status\":\"PENDING\",\"rate\":0.05,\"currency\":\"USD\"}"),
                CompareMode.STATUS_AND_BODY);

        assertThat(diffs).containsExactlyInAnyOrder(
                new Difference("$.status", DifferenceKind.VALUE, "\"APPROVED\"", "\"PENDING\""),
                new Difference("$.term", DifferenceKind.MISSING_IN_SERVICE, "12", null),
                new Difference("$.currency", DifferenceKind.ADDED_IN_SERVICE, null, "\"USD\""));
    }

    @Test
    void comparesArraysElementWise() throws Exception {
        List<Difference> diffs = comparator.compare(
                200, json("{\"items\":[{\"n\":1},{\"n\":2},{\"n\":3}]}"),
                200, json("{\"items\":[{\"n\":1},{\"n\":9}]}"),
                CompareMode.STATUS_AND_BODY);

        assertThat(diffs).containsExactlyInAnyOrder(
                new Difference("$.items[1].n", DifferenceKind.VALUE, "2", "9"),
                new Difference("$.items[2]", DifferenceKind.MISSING_IN_SERVICE, "{\"n\":3}", null));
    }

    @Test
    void typeChangeIsReportedOnce() throws Exception {
        List<Difference> diffs = comparator.compare(
                200, json("{\"amount\":{\"value\":10}}"),
                200, json("{\"amount\":10}"),
                CompareMode.STATUS_AND_BODY);

        assertThat(diffs).containsExactly(
                new Difference("$.amount", DifferenceKind.TYPE, "{\"value\":10}", "10"));
    }

    @Test
    void statusOnlyModeIgnoresBodies() throws Exception {
        List<Difference> diffs = comparator.compare(
                400, json("{\"message\":\"amount must be positive\"}"),
                400, json("{\"detail\":\"invalid\"}"),
                CompareMode.STATUS_ONLY);

        assertThat(diffs).isEmpty();
    }

    @Test
    void statusClassModeTreatsSameFamilyAsEqual() throws Exception {
        assertThat(comparator.compare(200, json("{}"), 201, json("{}"), CompareMode.STATUS_CLASS)).isEmpty();
        assertThat(comparator.compare(400, json("{}"), 422, json("{}"), CompareMode.STATUS_CLASS)).isEmpty();
        assertThat(comparator.compare(400, json("{}"), 500, json("{}"), CompareMode.STATUS_CLASS))
                .extracting(Difference::kind).containsExactly(DifferenceKind.STATUS);
    }

    @Test
    void aDifferentScaleIsAValueDifference() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper exact = com.fasterxml.jackson.databind.json.JsonMapper.builder()
                .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .disable(com.fasterxml.jackson.databind.cfg.JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES).build();

        List<Difference> diffs = comparator.compare(
                200, exact.readTree("{\"amount\":100.00,\"fee\":2.50}"),
                200, exact.readTree("{\"amount\":100.0,\"fee\":2.50}"),
                CompareMode.STATUS_AND_BODY);

        assertThat(diffs).containsExactly(new Difference("$.amount", DifferenceKind.VALUE, "100.00", "100.0"));
    }
}
