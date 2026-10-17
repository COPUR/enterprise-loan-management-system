package com.bank.parity.events;

import com.bank.parity.json.ExactJson;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Review m5: every path in the shipped {@code events.yaml} is read against a sample of what each side records, so
 * a path that names a field neither side carries (a typo, a renamed envelope field) fails here and not in a live
 * run, where it would silently drop the field from the comparison.
 *
 * <p>Samples live under {@code src/test/resources/events-samples}: {@code monolith/<DomainEventClass>.json} is the
 * payload the oracle recorder serves ({@code OracleEventRecorder}: the event's Jackson bean view without eventId,
 * occurredOn and eventType; ids as {@code {"value": ...}}, Money as {@code {"amount": <number at scale>,
 * "currency": "<code>"}}, LocalDate as an ISO string, enums by name); {@code outbox/<eventType>.json} is the outbox
 * envelope the service's envelope factory writes. Provenance: hand-built from the round-11 event classes
 * ({@code com.bank.loan.domain}, {@code com.bank.customer.domain}, {@code com.bank.payment.domain}) and the five
 * envelope factories (Loan, Customer, Payment, Risk, Compliance), and in round 12 from the open-finance and
 * payment-capability factories (ConsentEventEnvelopeFactory, PayeeVerificationEventEnvelopeFactory,
 * MandateEventEnvelopeFactory, BulkFileEventEnvelopeFactory, PayRequestEventEnvelopeFactory at the heads
 * COVERAGE.md names); not yet recorded from a live run. Replacing a sample with a recorded one must keep this
 * test green.
 */
class EventSamplesTest {

    private static final Path MAPPING = Path.of("../catalog/events.yaml");
    private static final Path SAMPLES = Path.of("src/test/resources/events-samples");
    private static final Set<String> ENVELOPE_KEYS = Set.of("eventId", "eventType", "occurredAt", "aggregateId",
            "aggregateVersion", "correlationId", "causationId", "producer", "data");

    @Test
    void everyMappedPathReadsAValueOnBothSidesSamplesAndTheTwoSidesMapToTheSameNeutralEvent() {
        EventMapping mapping = EventMapping.load(MAPPING);
        List<String> problems = new ArrayList<>();
        for (EventMapping.Spec spec : mapping.events().values()) {
            NeutralEvent monolith = null;
            if (spec.monolith() != null) {
                Path sample = SAMPLES.resolve("monolith").resolve(spec.monolith().type() + ".json");
                if (!Files.isRegularFile(sample)) {
                    problems.add(spec.name() + ": no monolith sample " + sample.getFileName());
                    continue;
                }
                JsonNode payload = read(sample);
                RecordedEvent recorded = new RecordedEvent(1, spec.monolith().basis(), spec.monolith().type(), null, null, payload);
                monolith = mapOne(mapping, Origin.MONOLITH, recorded, spec, problems);
            }
            Path sample = SAMPLES.resolve("outbox").resolve(spec.service().type() + ".json");
            if (!Files.isRegularFile(sample)) {
                problems.add(spec.name() + ": no outbox sample " + sample.getFileName());
                continue;
            }
            JsonNode envelope = read(sample);
            List<String> missingKeys = ENVELOPE_KEYS.stream().filter(k -> !envelope.has(k)).sorted().toList();
            if (!missingKeys.isEmpty()) {
                problems.add(spec.name() + ": the outbox envelope lacks " + missingKeys);
            }
            if (!spec.service().type().equals(envelope.path("eventType").asText())) {
                problems.add(spec.name() + ": the outbox sample's eventType is " + envelope.path("eventType").asText());
            }
            RecordedEvent recorded = new RecordedEvent(1, "outbox", spec.service().type(), null,
                    envelope.path("aggregateId").asText(), envelope);
            NeutralEvent service = mapOne(mapping, Origin.SERVICE, recorded, spec, problems);
            if (monolith != null && service != null) {
                if (!monolith.key().equals(service.key())) {
                    problems.add(spec.name() + ": the samples disagree on the key: " + monolith.key() + " / " + service.key());
                }
                if (!monolith.fields().equals(service.fields())) {
                    problems.add(spec.name() + ": the samples map to different neutral fields: " + monolith.fields()
                            + " / " + service.fields());
                }
            }
        }
        assertThat(problems).isEmpty();
    }

    /** A sample for a type the mapping no longer names is stale evidence: it must go with the spec. */
    @Test
    void everySampleBelongsToASpecOfTheShippedMapping() {
        EventMapping mapping = EventMapping.load(MAPPING);
        List<String> stray = new ArrayList<>();
        for (String side : List.of("monolith", "outbox")) {
            Origin origin = side.equals("monolith") ? Origin.MONOLITH : Origin.SERVICE;
            try (Stream<Path> files = Files.list(SAMPLES.resolve(side))) {
                files.map(f -> f.getFileName().toString())
                        .filter(f -> !f.endsWith(".json") || mapping.nameOf(origin, f.substring(0, f.length() - 5)).isEmpty())
                        .sorted()
                        .forEach(f -> stray.add(side + "/" + f));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        assertThat(stray).isEmpty();
    }

    private static NeutralEvent mapOne(EventMapping mapping, Origin origin, RecordedEvent recorded,
                                       EventMapping.Spec spec, List<String> problems) {
        EventMapping.Mapped mapped = mapping.map(origin, List.of(recorded));
        if (!mapped.unmappedTypes().isEmpty() || mapped.events().size() != 1) {
            problems.add(spec.name() + ": the " + origin + " sample did not map to one event");
            return null;
        }
        NeutralEvent event = mapped.events().getFirst();
        if (!spec.name().equals(event.name())) {
            problems.add(spec.name() + ": the " + origin + " sample mapped to " + event.name());
        }
        if (event.key() == null || event.key().isBlank()) {
            problems.add(spec.name() + ": the " + origin + " key path reads nothing in the sample");
        }
        for (Map.Entry<String, EventMapping.Field> field : spec.fields().entrySet()) {
            JsonNode value = event.fields().get(field.getKey());
            if (value == null || value.isNull()) {
                String path = origin == Origin.MONOLITH ? field.getValue().monolith() : field.getValue().service();
                problems.add(spec.name() + "." + field.getKey() + ": " + path + " reads nothing in the " + origin + " sample");
            }
        }
        return event;
    }

    /** Parsed as both event sources parse (ExactJson): a monolith 10000.00 keeps its scale, as in a live run. */
    private static JsonNode read(Path file) {
        try {
            return ExactJson.parse(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
