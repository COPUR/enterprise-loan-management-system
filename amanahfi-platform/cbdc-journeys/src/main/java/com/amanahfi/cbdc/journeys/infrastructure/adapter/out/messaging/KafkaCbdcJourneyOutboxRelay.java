package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.messaging;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class KafkaCbdcJourneyOutboxRelay {

    private final CbdcOutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final long ackTimeoutMs;

    public KafkaCbdcJourneyOutboxRelay(
            CbdcOutboxRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${amanahfi.cbdc.journeys.outbox.ack-timeout-ms:5000}") long ackTimeoutMs
    ) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.ackTimeoutMs = ackTimeoutMs;
    }

    public RelaySummary relayPending() {
        List<CbdcOutboxEvent> pending = outboxRepository.findPendingOrFailed();
        int published = 0;
        int failed = 0;
        for (CbdcOutboxEvent event : pending) {
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    event.topic(),
                    null,
                    event.mandateId(),
                    event.payloadJson(),
                    List.of(
                            header("ce_specversion", event.ceSpecversion()),
                            header("ce_id", event.ceId()),
                            header("ce_type", event.ceType()),
                            header("ce_source", event.ceSource()),
                            header("ce_time", event.ceTime().toString()),
                            header("traceparent", event.traceparent()),
                            header("mandateid", event.mandateId())
                    )
            );
            try {
                kafkaTemplate.send(record).get(ackTimeoutMs, TimeUnit.MILLISECONDS);
                outboxRepository.markDelivery(event.ceId(), CbdcOutboxEvent.DeliveryStatus.PUBLISHED);
                published++;
            } catch (Exception ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                outboxRepository.markDelivery(event.ceId(), CbdcOutboxEvent.DeliveryStatus.FAILED);
                failed++;
            }
        }
        return new RelaySummary(published, failed);
    }

    private static RecordHeader header(String name, String value) {
        return new RecordHeader(name, (value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
    }

    public record RelaySummary(int publishedCount, int failedCount) {
    }
}
