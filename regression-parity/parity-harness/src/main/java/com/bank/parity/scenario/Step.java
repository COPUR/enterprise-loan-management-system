package com.bank.parity.scenario;

import com.bank.parity.compare.CompareMode;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One API call, described in neutral (monolith) terms: the operation id is resolved to a concrete
 * method and path per target by its route table.
 *
 * @param captures       variable name to JSON path read from the response, per target; {@code header:Name}
 *                       reads a response header instead (case-insensitive)
 * @param ignore         extra volatile paths for this step only
 * @param expectStatus   what the oracle must answer; a different oracle status flags the catalog entry
 * @param headers        request headers for this step (templated; override route headers of the same name)
 * @param query          query parameters, in order (templated)
 * @param compareHeaders response headers compared between the sides, reported as {@code $headers.<Name>}
 */
public record Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                   Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus,
                   Map<String, String> headers, Map<String, String> query, List<String> compareHeaders) {

    public Step {
        pathParams = pathParams == null ? Map.of() : Map.copyOf(pathParams);
        captures = captures == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(captures));
        compare = compare == null ? CompareMode.STATUS_AND_BODY : compare;
        ignore = ignore == null ? List.of() : List.copyOf(ignore);
        headers = headers == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        query = query == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(query));
        compareHeaders = compareHeaders == null ? List.of() : List.copyOf(compareHeaders);
    }

    public Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus) {
        this(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, null, null, null);
    }
}
