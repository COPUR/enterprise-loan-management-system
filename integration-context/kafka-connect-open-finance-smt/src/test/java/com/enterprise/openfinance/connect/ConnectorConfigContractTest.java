package com.enterprise.openfinance.connect;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
    private static final Pattern CLIENT_OVERRIDE = Pattern.compile("^(producer|consumer|admin)\\.override\\.");
    private static final Set<String> HELM_ONLY_DIFFERENCES = Set.of("database.sslrootcert", "custom.metric.tags");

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

    /**
     * RESTRICTED is the higher classification (ADR-006 3), so every path the privacy policy protects
     * under CONFIDENTIAL is protected at least as strongly under RESTRICTED, where MASK is stronger
     * than HASH (HLD 3 principle 4, 11.3). Paths are compared exactly, so a broader RESTRICTED
     * pattern does not count as cover.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void restrictedPolicyIsAtLeastAsProtectiveAsConfidential(Definition definition) {
        Map<String, String> config = definition.load();
        Map<String, Map<String, Integer>> protection = protectionByClassification(
                config.get("transforms.privacy.policy.rules"));
        Map<String, Integer> confidential = protection.getOrDefault("CONFIDENTIAL", Map.of());
        Map<String, Integer> restricted = protection.getOrDefault("RESTRICTED", Map.of());

        if (ConnectorConfigs.list(config.get("transforms.privacy.allowed.classifications")).contains("RESTRICTED")) {
            assertThat(confidential)
                    .as("%s CONFIDENTIAL paths under RESTRICTED", definition.name())
                    .allSatisfy((path, strength) -> assertThat(restricted.getOrDefault(path, 0))
                            .as("%s RESTRICTED protection of %s", definition.name(), path)
                            .isGreaterThanOrEqualTo(strength));
        }
    }

    /**
     * The worker owns every Kafka client setting: the HLD 20 producer settings and the transport
     * identity (HLD 18.1, 18.2) are worker configuration, and the worker's client override policy is
     * None (XD-05). A connector definition therefore carries no client override, which would also be
     * rejected at registration.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void connectorConfigsCarryNoClientOverrides(Definition definition) {
        assertThat(definition.load().keySet())
                .as("%s client overrides", definition.name())
                .noneMatch(key -> CLIENT_OVERRIDE.matcher(key).find());
    }

    /**
     * The Helm ConfigMap and the local reference JSON define the same payment connector. They may
     * differ only in the database CA certificate path, which only the TLS deployment mounts, and the
     * environment metric tag.
     */
    @Test
    void helmConnectorConfigMatchesLocalReferenceConfig() {
        Map<String, String> local = new TreeMap<>(Definition.PAYMENT_LOCAL.load());
        Map<String, String> helm = new TreeMap<>(Definition.PAYMENT_HELM.load());
        local.keySet().removeAll(HELM_ONLY_DIFFERENCES);
        helm.keySet().removeAll(HELM_ONLY_DIFFERENCES);

        assertThat(helm).as("rendered Helm connector.json without %s", HELM_ONLY_DIFFERENCES).isEqualTo(local);
    }

    /**
     * A contract or privacy violation stops the task (HLD 11.2). Quarantine entries are approved
     * per environment and never committed, so the committed definitions carry the key empty and keep
     * the fail-closed error settings (XD-07).
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void committedConfigsCarryNoStandingQuarantineAndStayFailClosed(Definition definition) {
        assertThat(definition.load())
                .as(definition.name())
                .containsEntry("transforms.contract.quarantine.entries", "")
                .containsEntry("errors.tolerance", "none")
                .containsEntry("errors.log.enable", "true")
                .containsEntry("errors.log.include.messages", "false")
                .containsEntry("errors.max.retries", "-1");
    }

    /** Protection strength per classification and path: MASK 2, HASH 1, none 0. */
    private static Map<String, Map<String, Integer>> protectionByClassification(String rules) {
        Map<String, Map<String, Integer>> result = new HashMap<>();
        for (String rule : ConnectorConfigs.list(rules)) {
            String[] parts = rule.split("\\|", -1);
            assertThat(parts).as("policy rule %s", rule).hasSize(3);
            int strength = switch (parts[1].trim().toUpperCase(Locale.ROOT)) {
                case "MASK" -> 2;
                case "HASH" -> 1;
                default -> throw new AssertionError("Unknown policy action in " + rule);
            };
            result.computeIfAbsent(parts[0].trim().toUpperCase(Locale.ROOT), ignored -> new HashMap<>())
                    .merge(parts[2].trim(), strength, Math::max);
        }
        return result;
    }
}
