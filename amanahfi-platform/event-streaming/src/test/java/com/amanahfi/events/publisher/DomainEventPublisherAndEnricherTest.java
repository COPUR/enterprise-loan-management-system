package com.amanahfi.events.publisher;

import com.amanahfi.events.config.KafkaConfiguration;
import com.amanahfi.events.domain.DomainEvent;
import com.amanahfi.events.domain.EventMetadata;
import com.amanahfi.events.domain.IslamicBankingEvent;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DomainEventPublisherAndEnricherTest {

    @SuppressWarnings("unchecked")
    @Test
    void shouldEnrichAndRouteIslamicCbdcMurabahaAndGeneralDomainEvents() throws Exception {
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        EventMetadataEnricher enricher = new EventMetadataEnricher();
        DomainEventPublisher publisher = new DomainEventPublisher(kafkaTemplate, enricher);

        when(kafkaTemplate.send(any(ProducerRecord.class))).thenAnswer(inv -> {
            ProducerRecord<String, Object> rec = inv.getArgument(0);
            RecordMetadata rm = new RecordMetadata(new TopicPartition(rec.topic(), 0), 0L, 1, 0L, 0, 0);
            return CompletableFuture.completedFuture(new SendResult<>(rec, rm));
        });

        IslamicBankingEvent cbdc = new SampleIslamicEvent("WAL-1", "CbdcPaymentSettled", Instant.now(), "CORR-1");
        IslamicBankingEvent murabaha = new SampleIslamicEvent("MUR-1", "MurabahaContractActivated", null, null);
        IslamicBankingEvent account = new SampleIslamicEvent("ACC-1", "AccountCreated", Instant.now(), null);
        IslamicBankingEvent compliance = new SampleIslamicEvent("CMP-1", "ComplianceCheckPassed", Instant.now(), null);
        DomainEvent customer = new SamplePlainEvent("CUS-1", "CustomerRegistered");
        DomainEvent unknown = new SamplePlainEvent("OTH-1", "AuditPing");

        SendResult<String, Object> cbdcResult = publisher.publish(cbdc).get();
        assertThat(cbdcResult.getProducerRecord().topic()).isEqualTo("amanahfi.payments");
        assertThat(new String(cbdcResult.getProducerRecord().headers().lastHeader("digital-currency").value(), StandardCharsets.UTF_8))
                .isEqualTo("UAE-DIRHAM");
        assertThat(new String(cbdcResult.getProducerRecord().headers().lastHeader("cbdc-compliant").value(), StandardCharsets.UTF_8))
                .isEqualTo("true");

        assertThat(publisher.publish(murabaha).get().getProducerRecord().topic()).isEqualTo("amanahfi.murabaha");
        assertThat(publisher.publish(account).get().getProducerRecord().topic()).isEqualTo("amanahfi.accounts");
        assertThat(publisher.publish(compliance).get().getProducerRecord().topic()).isEqualTo("amanahfi.compliance");
        assertThat(publisher.publish(customer).get().getProducerRecord().topic()).isEqualTo("amanahfi.customers");
        assertThat(publisher.publish(unknown).get().getProducerRecord().topic()).isEqualTo("amanahfi.general");

        publisher.publishBatch(List.of(cbdc, murabaha)).get();
        verify(kafkaTemplate, times(8)).send(any(ProducerRecord.class));

        EventMetadata murabahaMeta = enricher.enrich(murabaha);
        assertThat(murabahaMeta.isShariahApproved()).isTrue();
        assertThat(murabahaMeta.getComplianceType()).isEqualTo("SHARIA");
        assertThat(murabahaMeta.getAuditLevel()).isEqualTo("HIGH");
    }

    @SuppressWarnings("unchecked")
    @Test
    void shouldHandleKafkaSendFailureGracefullyWithoutThrowingOutOfPublish() {
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        DomainEventPublisher publisher = new DomainEventPublisher(kafkaTemplate, new EventMetadataEnricher());
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        CompletableFuture<SendResult<String, Object>> failed = publisher.publish(
                new SamplePlainEvent("ACC-FAIL", "AccountFrozen"));
        assertThat(failed).isCompletedExceptionally();

        EventMetadata fullMeta = EventMetadata.builder()
                .eventId("E1")
                .eventType("Custom")
                .aggregateId("A1")
                .aggregateType("Unknown")
                .causationId("C0")
                .tenantId("TENANT-1")
                .userId("USR-1")
                .sessionId("SES-1")
                .build();
        assertThat(fullMeta.getCausationId()).isEqualTo("C0");
        assertThat(fullMeta.getTenantId()).isEqualTo("TENANT-1");
        assertThat(fullMeta.getUserId()).isEqualTo("USR-1");
        assertThat(fullMeta.getSessionId()).isEqualTo("SES-1");

        KafkaConfiguration kafkaCfg = new KafkaConfiguration();
        ReflectionTestUtils.setField(kafkaCfg, "bootstrapServers", "localhost:9092");
        ReflectionTestUtils.setField(kafkaCfg, "replicationFactor", 1);
        ReflectionTestUtils.setField(kafkaCfg, "partitions", 3);
        assertThat(kafkaCfg.kafkaTemplate().getDefaultTopic()).isEqualTo("amanahfi.general");
        assertThat(kafkaCfg.consumerFactory()).isNotNull();
        assertThat(kafkaCfg.customersTopic().name()).isEqualTo("amanahfi.customers");
        assertThat(kafkaCfg.accountsTopic().name()).isEqualTo("amanahfi.accounts");
        assertThat(kafkaCfg.paymentsTopic().numPartitions()).isEqualTo(6);
        assertThat(kafkaCfg.murabahaTopic().name()).isEqualTo("amanahfi.murabaha");
        assertThat(kafkaCfg.complianceTopic().name()).isEqualTo("amanahfi.compliance");
        assertThat(kafkaCfg.generalTopic().name()).isEqualTo("amanahfi.general");
        assertThat(kafkaCfg.auditTopic().replicationFactor()).isEqualTo((short) 2);
    }

    private record SampleIslamicEvent(
            String aggregateId,
            String eventType,
            Instant timestamp,
            String correlationId
    ) implements IslamicBankingEvent {
        @Override public String getAggregateId() { return aggregateId; }
        @Override public String getEventType() { return eventType; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getCorrelationId() { return correlationId; }
    }

    private record SamplePlainEvent(String aggregateId, String eventType) implements DomainEvent {
        @Override public String getAggregateId() { return aggregateId; }
        @Override public String getEventType() { return eventType; }
        @Override public Instant getTimestamp() { return Instant.now(); }
    }
}
