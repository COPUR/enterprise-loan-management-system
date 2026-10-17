package com.bank.parity.oracle.events;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * The parity harness's read of the oracle's domain events (section 2.1 of the parity design). Present only
 * with {@code oracle.parity-endpoints.enabled=true}; otherwise the path is unmapped and answers like any other
 * unknown path (404 behind authentication).
 * <pre>
 * GET /__oracle/events/watermark   -> {"recorder":"on","watermark":17}
 * GET /__oracle/events?since=17    -> {"recorder":"on","watermark":19,"events":[{"seq":18,"basis":"registered",
 *                                      "type":"LoanDisbursedEvent","aggregateType":"Loan","aggregateId":"LOAN-1",
 *                                      "payload":{...}}, ...]}
 * </pre>
 */
@RestController
@RequestMapping("/__oracle/events")
@ConditionalOnProperty(prefix = "oracle.parity-endpoints", name = "enabled", havingValue = "true")
public class OracleEventsController {

    private final OracleEventRecorder recorder;

    public OracleEventsController(OracleEventRecorder recorder) {
        this.recorder = recorder;
    }

    @GetMapping("/watermark")
    public Map<String, Object> watermark() {
        return Map.of("recorder", "on", "watermark", recorder.watermark());
    }

    @GetMapping
    public Map<String, Object> since(@RequestParam(name = "since", defaultValue = "0") long since) {
        List<RecordedEvent> events = recorder.since(since);
        return Map.of("recorder", "on", "watermark", recorder.watermark(), "events", events);
    }
}
