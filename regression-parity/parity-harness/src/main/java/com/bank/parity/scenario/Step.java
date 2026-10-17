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
 * @param pauseMs        wait this long before the step is played (once, before either side), for services that
 *                       move a resource forward on a schedule; 0 for none
 * @param sameAs         an earlier step of the scenario whose service answer (status and normalised body) this step
 *                       must repeat exactly, whatever {@code compare} says; null for none
 * @param expectEvents   the neutral event names (events.yaml) the monolith must record during this step, as a
 *                       multiset; an oracle guard like {@code expectStatus}: any other set is ORACLE_MISMATCH. Empty
 *                       means "not checked", not "none expected"
 * @param readBackActor  the actor that plays this write's read-back (state.yaml) instead of the one the table
 *                       names, when the reader must differ from the writer (the PSU authorises a consent, the
 *                       owning TPP reads it); null for the table's actor
 * @param expectServiceEvents the neutral event names the services side must write during this step, each with its
 *                       exact count: the twin of {@code expectEvents} for the side under test. Any other count is
 *                       {@code SERVICE_EVENT_EXPECTED}, a REGRESSION no rule accepts, which is how a missing event
 *                       is caught where the monolith emits none. Empty means "not checked" (a name not listed is
 *                       left to the comparison and the registry)
 */
public record Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                   Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus,
                   Map<String, String> headers, Map<String, String> query, List<String> compareHeaders,
                   long pauseMs, String sameAs, List<String> expectEvents, String readBackActor,
                   Map<String, Integer> expectServiceEvents) {

    public Step {
        if (pauseMs < 0) {
            throw new IllegalArgumentException("step " + id + ": pauseMs must not be negative");
        }
        expectServiceEvents = expectServiceEvents == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(expectServiceEvents));
        expectServiceEvents.forEach((name, count) -> {
            if (name == null || name.isBlank() || count == null || count < 0) {
                throw new IllegalArgumentException("step " + id + ": expectServiceEvents maps an event name to a count >= 0, not "
                        + name + ": " + count);
            }
        });
        pathParams = pathParams == null ? Map.of() : Map.copyOf(pathParams);
        captures = captures == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(captures));
        compare = compare == null ? CompareMode.STATUS_AND_BODY : compare;
        ignore = ignore == null ? List.of() : List.copyOf(ignore);
        headers = headers == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        query = query == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(query));
        compareHeaders = compareHeaders == null ? List.of() : List.copyOf(compareHeaders);
        expectEvents = expectEvents == null ? List.of() : List.copyOf(expectEvents);
    }

    public Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus,
                Map<String, String> headers, Map<String, String> query, List<String> compareHeaders, long pauseMs,
                String sameAs, List<String> expectEvents, String readBackActor) {
        this(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, headers, query,
                compareHeaders, pauseMs, sameAs, expectEvents, readBackActor, null);
    }

    public Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus,
                Map<String, String> headers, Map<String, String> query, List<String> compareHeaders, long pauseMs,
                String sameAs, List<String> expectEvents) {
        this(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, headers, query,
                compareHeaders, pauseMs, sameAs, expectEvents, null);
    }

    /** The same step expecting the services side to write exactly these events. */
    public Step withExpectServiceEvents(Map<String, Integer> expected) {
        return new Step(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, headers, query,
                compareHeaders, pauseMs, sameAs, expectEvents, readBackActor, expected);
    }

    public Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus,
                Map<String, String> headers, Map<String, String> query, List<String> compareHeaders, long pauseMs,
                String sameAs) {
        this(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, headers, query,
                compareHeaders, pauseMs, sameAs, null);
    }

    public Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus,
                Map<String, String> headers, Map<String, String> query, List<String> compareHeaders, long pauseMs) {
        this(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, headers, query,
                compareHeaders, pauseMs, null);
    }

    public Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus,
                Map<String, String> headers, Map<String, String> query, List<String> compareHeaders) {
        this(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, headers, query,
                compareHeaders, 0L);
    }

    public Step(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                Map<String, String> captures, CompareMode compare, List<String> ignore, Integer expectStatus) {
        this(id, operation, actor, pathParams, body, captures, compare, ignore, expectStatus, null, null, null);
    }
}
