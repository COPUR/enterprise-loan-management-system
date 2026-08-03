package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.config.SslConfigs;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class KafkaClientSecurityPropertiesTest {

    @Test
    void shouldApplyTlsAndSaslSettingsWithoutTransformingSecrets() {
        KafkaClientSecurityProperties properties = new KafkaClientSecurityProperties();
        properties.setProtocol("SASL_SSL");
        properties.setSaslMechanism("SCRAM-SHA-512");
        properties.setSaslJaasConfig("org.example.Login required username='provider' password='secret';");
        properties.setSslTruststoreLocation("/etc/kafka/truststore.p12");
        properties.setSslTruststorePassword("changeit");

        Map<String, Object> target = new LinkedHashMap<>();
        properties.applyTo(target);

        assertThat(target)
                .containsEntry(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SASL_SSL")
                .containsEntry(SaslConfigs.SASL_MECHANISM, "SCRAM-SHA-512")
                .containsEntry(SslConfigs.SSL_TRUSTSTORE_TYPE_CONFIG, "PKCS12")
                .containsEntry(SslConfigs.SSL_ENDPOINT_IDENTIFICATION_ALGORITHM_CONFIG, "https")
                .containsEntry(SslConfigs.SSL_TRUSTSTORE_PASSWORD_CONFIG, "changeit");
    }

    @Test
    void shouldFailClosedWhenSecurityProtocolIsBlank() {
        KafkaClientSecurityProperties properties = new KafkaClientSecurityProperties();
        properties.setProtocol(" ");

        assertThatThrownBy(() -> properties.applyTo(new LinkedHashMap<>()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("protocol");
    }
}
