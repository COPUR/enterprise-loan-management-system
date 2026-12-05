package com.amanahfi.payments.cbdc.infrastructure.messaging;

import com.amanahfi.payments.cbdc.domain.CbdcDomainEvent;
import com.amanahfi.payments.cbdc.infrastructure.persistence.CbdcMvpEventJpaEntity;
import com.amanahfi.payments.cbdc.infrastructure.persistence.CbdcMvpEventJpaRepository;
import com.amanahfi.payments.cbdc.port.out.CbdcEventOutboxPort;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class CbdcKafkaEventPublisher implements CbdcEventOutboxPort {

    private static final String CE_SOURCE = "https://api.amanahfi.ae/cbdc/digital-dirham";
    private static final String CE_SPECVERSION = "1.0";

    private final CbdcMvpEventJpaRepository eventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public CbdcKafkaEventPublisher(
        CbdcMvpEventJpaRepository eventRepository,
        KafkaTemplate<String, String> kafkaTemplate,
        ObjectMapper objectMapper
    ) {
        this.eventRepository = eventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void publishAndRecord(List<CbdcDomainEvent> events, String traceparent) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (CbdcDomainEvent event : events) {
            String payloadJson = serializeEvent(event);
            eventRepository.saveAndFlush(new CbdcMvpEventJpaEntity(
                event.eventId(),
                event.topic(),
                event.aggregateId(),
                event.eventName(),
                event.mandateId(),
                traceparent,
                payloadJson,
                event.occurredAt()
            ));

            ProducerRecord<String, String> record = new ProducerRecord<>(
                event.topic(),
                event.aggregateId(),
                payloadJson
            );
            addHeader(record, "ce_id", event.eventId());
            addHeader(record, "ce_type", event.ceType());
            addHeader(record, "ce_source", CE_SOURCE);
            addHeader(record, "ce_specversion", CE_SPECVERSION);
            addHeader(record, "ce_time", event.occurredAt().toString());
            addHeader(record, "traceparent", traceparent);
            if (event.mandateId() != null && !event.mandateId().isBlank()) {
                addHeader(record, "mandateid", event.mandateId());
            }

            try {
                kafkaTemplate.send(record).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted awaiting Kafka ACK for CBDC event " + event.eventId(), ex);
            } catch (ExecutionException | TimeoutException ex) {
                throw new IllegalStateException("Kafka ACK failed for CBDC event " + event.eventId(), ex);
            }
        }
    }

    @Override
    public List<RecordedEvent> findByAggregateId(String aggregateId) {
        return eventRepository.findByAggregateIdOrderByOccurredAtAsc(aggregateId).stream()
            .map(e -> new RecordedEvent(
                e.getEventId(),
                e.getTopic(),
                e.getAggregateId(),
                e.getEventType(),
                e.getEventType(),
                e.getMandateId(),
                e.getTraceparent(),
                e.getOccurredAt()
            ))
            .toList();
    }

    private String serializeEvent(CbdcDomainEvent event) {
        Object payload = switch (event) {
            case CbdcDomainEvent.DigitalDirhamCreatedEvent created -> new CreatedPayload(
                created.eventId(),
                created.walletId(),
                created.ownerId(),
                created.lfiId(),
                created.balanceMinor().longValueExact(),
                created.mandateId(),
                created.occurredAt()
            );
            case CbdcDomainEvent.DigitalDirhamTransactionConfirmedEvent confirmed -> new TransferPayload(
                confirmed.eventId(),
                confirmed.transferId(),
                confirmed.idempotencyKey(),
                confirmed.fromWalletId(),
                confirmed.toWalletId(),
                confirmed.amountMinor().longValueExact(),
                confirmed.mandateId(),
                confirmed.occurredAt()
            );
            case CbdcDomainEvent.DigitalDirhamFrozenEvent frozen -> new FrozenPayload(
                frozen.eventId(),
                frozen.walletId(),
                frozen.reason(),
                frozen.mandateId(),
                frozen.occurredAt()
            );
        };
        return objectMapper.writeValueAsString(payload);
    }

    private static void addHeader(ProducerRecord<String, String> record, String key, String value) {
        record.headers().add(new RecordHeader(key, value.getBytes(StandardCharsets.UTF_8)));
    }

    private record CreatedPayload(
        String eventId,
        String walletId,
        String ownerId,
        String lfiId,
        long balanceMinor,
        String mandateId,
        Instant occurredAt
    ) {
    }

    private record TransferPayload(
        String eventId,
        String transferId,
        String idempotencyKey,
        String fromWalletId,
        String toWalletId,
        long amountMinor,
        String mandateId,
        Instant occurredAt
    ) {
    }

    private record FrozenPayload(
        String eventId,
        String walletId,
        String reason,
        String mandateId,
        Instant occurredAt
    ) {
    }
}
