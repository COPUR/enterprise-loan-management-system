package com.enterprise.openfinance.connect;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariants every committed Open Finance connector definition must hold, because they are part of
 * the published wire contract (HLD 10.1, 12.3).
 */
class ConnectorConfigContractTest {

    private static final String STRING_CONVERTER = "org.apache.kafka.connect.storage.StringConverter";
    private static final String SIMPLE_HEADER_CONVERTER = "org.apache.kafka.connect.storage.SimpleHeaderConverter";
    private static final String TOPIC_NAME_MATCHES = "org.apache.kafka.connect.transforms.predicates.TopicNameMatches";
    private static final String DEBEZIUM_CONTROL_PREDICATE = "isDebeziumControl";
    private static final String HEARTBEAT_PREFIX = "open-finance-connect-heartbeat";

    /**
     * The key is the raw UTF-8 aggregate id, the value is the sanitized contract JSON exactly as the
     * privacy SMT validated it, and headers are plain UTF-8 strings. No converter sub-setting may
     * change the default UTF-8 encoding.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void convertersPinTheWireContract(Definition definition) {
        Map<String, String> config = definition.load();

        assertThat(config)
                .as(definition.name())
                .containsEntry("key.converter", STRING_CONVERTER)
                .containsEntry("value.converter", STRING_CONVERTER)
                .containsEntry("header.converter", SIMPLE_HEADER_CONVERTER)
                .containsEntry("transforms.outbox.table.expand.json.payload", "false");
        assertThat(config.keySet())
                .as("%s converter sub-settings", definition.name())
                .noneMatch(key -> key.startsWith("key.converter.")
                        || key.startsWith("value.converter.")
                        || key.startsWith("header.converter."));
    }

    /**
     * The privacy SMT is skipped only for this connector's heartbeat topic. Every other record,
     * including records EventRouter passes through unrouted, is still classified and fails closed
     * (HLD 3 principle 4, 11.4). A positive provider-topic predicate would fail open.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void privacyTransformIsGatedByNegatedDebeziumControlPredicate(Definition definition) {
        Map<String, String> config = definition.load();
        String topicPrefix = config.get("topic.prefix");
        String outboxPredicate = config.get("transforms.outbox.predicate");

        assertThat(config)
                .as(definition.name())
                .containsEntry("transforms.privacy.predicate", DEBEZIUM_CONTROL_PREDICATE)
                .containsEntry("transforms.privacy.negate", "true")
                .containsEntry("predicates." + DEBEZIUM_CONTROL_PREDICATE + ".type", TOPIC_NAME_MATCHES)
                .containsEntry("transforms.contract.predicate", outboxPredicate)
                .containsEntry("predicates." + outboxPredicate + ".type", TOPIC_NAME_MATCHES);
        assertThat(ConnectorConfigs.list(config.get("predicates")))
                .as("%s predicates", definition.name())
                .containsExactly(outboxPredicate, DEBEZIUM_CONTROL_PREDICATE);

        Pattern control = Pattern.compile(config.get("predicates." + DEBEZIUM_CONTROL_PREDICATE + ".pattern"));
        String heartbeatTopic = HEARTBEAT_PREFIX + "." + topicPrefix;
        assertThat(control.matcher(heartbeatTopic).matches())
                .as("%s heartbeat topic %s", definition.name(), heartbeatTopic)
                .isTrue();
        assertThat(Stream.of(
                "openfinance.provider.payment.v1",
                "openfinance.provider.consent.v1",
                "opf.open_finance.event_outbox",
                "opf-consent.consent_authorization.event_outbox",
                "opf.transaction",
                "opf-consent.transaction",
                "opf.open_finance.other_table",
                "__debezium-heartbeat." + topicPrefix,
                HEARTBEAT_PREFIX + ".opf",
                HEARTBEAT_PREFIX + ".opf-consent",
                heartbeatTopic + ".extra"
        ).filter(topic -> !topic.equals(heartbeatTopic)))
                .as("%s topics the privacy SMT must still classify", definition.name())
                .allSatisfy(topic -> assertThat(control.matcher(topic).matches()).as(topic).isFalse());

        Pattern outbox = Pattern.compile(config.get("predicates." + outboxPredicate + ".pattern"));
        assertThat(outbox.matcher(topicPrefix + "." + config.get("table.include.list")).matches())
                .as("%s outbox predicate matches the captured outbox table", definition.name())
                .isTrue();
    }

    /**
     * Nothing consumes the raw transaction-metadata stream, so it is not produced. Heartbeats keep the
     * replication slot advancing (HLD 3.1, 21.1) and go to the governed, Connect-owned topic.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void transactionMetadataIsDisabledAndHeartbeatTopicIsGoverned(Definition definition) {
        Map<String, String> config = definition.load();

        assertThat(config)
                .as(definition.name())
                .containsEntry("provide.transaction.metadata", "false")
                .containsEntry("topic.heartbeat.prefix", HEARTBEAT_PREFIX)
                .doesNotContainKey("topic.heartbeat.name");
        assertThat(Long.parseLong(config.get("heartbeat.interval.ms")))
                .as("%s heartbeat.interval.ms", definition.name())
                .isPositive();
    }
}
