package com.amanahfi.payments.acceptance.support;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Component
public class KafkaCloudEventsSpy {

    private static final String TRACEPARENT_REGEX = "^[0-9a-f]{2}-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}$";

    private final List<ConsumerRecord<String, String>> captured = new ArrayList<>();
    private Consumer<String, String> consumer;

    public void startOrReset() {
        if (consumer == null) {
            Properties props = new Properties();
            props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, CbdcAcceptanceContainers.KAFKA.getBootstrapServers());
            props.put(ConsumerConfig.GROUP_ID_CONFIG, "cbdc-acc-verifier-" + UUID.randomUUID());
            props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
            props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
            props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
            props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
            consumer = new org.apache.kafka.clients.consumer.KafkaConsumer<>(props);
            consumer.subscribe(List.of("amanahfi.cbdc.wallet.events.v1", "amanahfi.cbdc.transfer.events.v1"));
            consumer.poll(Duration.ofMillis(500));
        } else {
            // Drain any stale records from prior scenario
            consumer.poll(Duration.ofMillis(200));
        }
        captured.clear();
    }

    public List<ConsumerRecord<String, String>> pollUntilCount(String topic, int minCount, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(200));
            polled.forEach(captured::add);
            long matching = captured.stream().filter(r -> topic.equals(r.topic())).count();
            if (matching >= minCount) {
                break;
            }
        }
        return captured.stream().filter(r -> topic.equals(r.topic())).toList();
    }

    public void assertCloudEventsHeadersPresent(ConsumerRecord<String, String> record, boolean expectMandateId) {
        String ceId = header(record, "ce_id");
        String ceType = header(record, "ce_type");
        String ceSpec = header(record, "ce_specversion");
        String ceSource = header(record, "ce_source");
        String ceTime = header(record, "ce_time");
        String traceparent = header(record, "traceparent");
        String mandateId = header(record, "mandateid");

        assertThat(ceId).isNotBlank();
        assertThat(ceType).isNotBlank();
        assertThat(ceSpec).isEqualTo("1.0");
        assertThat(ceSource).isNotBlank();
        assertThat(ceTime).isNotBlank();
        assertThat(traceparent).matches(TRACEPARENT_REGEX);
        if (expectMandateId) {
            assertThat(mandateId).isNotBlank();
        }
    }

    public static String header(ConsumerRecord<String, String> record, String key) {
        Header h = record.headers().lastHeader(key);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }
}
