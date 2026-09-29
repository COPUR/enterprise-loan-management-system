package com.enterprise.openfinance.connect;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
    private static final String CHART_VALUES =
            "open-finance-context/open-finance-infrastructure/helm/open-finance-provider/values.yaml";
    private static final String ALLOWLIST_VARIABLE = "CONNECT_CONFIG_PROVIDERS_ENV_PARAM_ALLOWLIST_PATTERN";
    private static final String SANITIZE_PATTERN = "custom.sanitize.pattern";
    /** References whose resolved value is a secret: a database password or the PII hash salt. */
    private static final Pattern SECRET_REFERENCE =
            Pattern.compile("\\$\\{env:(OPF_PII_HASH_SALT|[A-Z0-9_]*PASSWORD)}");
    /** The local Connect workers: compose file and service. */
    private static final Map<String, String> COMPOSE_CONNECT_WORKERS = Map.of(
            "docker-compose.yml", "kafka-connect",
            "docker-compose.open-finance-eventing.yml", "opf-kafka-connect");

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
     * Kafka Connect resolves {@code ${env:...}} before a task starts, and Debezium then logs every task
     * setting at INFO ("Starting PostgresConnectorTask with configuration"), masking only the keys that
     * match custom.sanitize.pattern in full. The default pattern does not match
     * transforms.privacy.hash.salt, so every definition sets the pattern and it must match every setting
     * that references a secret; otherwise the resolved salt or database password reaches the log
     * pipeline (HLD 11.3, 11.5, 18.3; UAE-C10). The connector-chain suite checks the pattern against
     * Debezium's own masking and the connect-runtime suite against the real worker log.
     */
    @ParameterizedTest
    @EnumSource(Definition.class)
    void debeziumTaskLogMasksEverySettingThatReferencesASecret(Definition definition) {
        Map<String, String> config = definition.load();
        Set<String> secretSettings = new TreeSet<>();
        config.forEach((key, value) -> {
            if (SECRET_REFERENCE.matcher(value).find()) {
                secretSettings.add(key);
            }
        });

        assertThat(secretSettings)
                .as("%s settings that reference a secret", definition.name())
                .contains("database.password", "transforms.privacy.hash.salt");
        assertThat(config).as(definition.name()).containsKey(SANITIZE_PATTERN);
        Pattern masked = Pattern.compile(config.get(SANITIZE_PATTERN));
        assertThat(secretSettings).allSatisfy(key -> assertThat(masked.matcher(key).matches())
                .as("%s %s masks %s", definition.name(), SANITIZE_PATTERN, key)
                .isTrue());
    }

    /**
     * The chart's payment connector and the consent connector run on the same Kubernetes Connect
     * workers (deployment doc 13), where PostgreSQL must use sslmode=verify-full (deployment doc 5,
     * HLD 18.1). Without database.sslrootcert pgjdbc falls back to ~/.postgresql/root.crt and cannot
     * verify the server, so both definitions carry the same database connection and TLS settings, each
     * resolved from its own variable family.
     */
    @Test
    void kubernetesDefinitionsCarryTheSameDatabaseConnectionAndTlsSettings() {
        Map<String, String> payment = databaseSettings(Definition.PAYMENT_HELM.load());
        Map<String, String> consent = databaseSettings(Definition.CONSENT.load());
        Map<String, String> expectedConsent = new TreeMap<>();
        payment.forEach((key, value) ->
                expectedConsent.put(key, value.replace("${env:OPF_DB_", "${env:OPF_CONSENT_DB_")));

        assertThat(payment)
                .as("chart payment connector database settings")
                .containsEntry("database.sslmode", "${env:OPF_DB_SSL_MODE}")
                .containsEntry("database.sslrootcert", "${env:OPF_DB_SSL_ROOT_CERT}");
        assertThat(consent).as("consent connector database settings").isEqualTo(expectedConsent);
    }

    /**
     * The workers' EnvVarConfigProvider admits exactly the variables the committed connectors
     * reference (XD-05): every reference resolves, and a connector registered on the workers can
     * resolve no other variable. The chart and both local compose workers use the same allowlist.
     */
    @Test
    void configProviderAllowlistAdmitsExactlyTheReferencedVariables() throws IOException {
        Set<String> referenced = new TreeSet<>();
        for (Definition definition : Definition.values()) {
            referenced.addAll(ConnectorConfigs.environmentReferences(definition.load()));
        }
        Map<String, String> allowlists = workerAllowlists();

        assertThat(allowlists).as("Connect worker allowlists").hasSize(1 + COMPOSE_CONNECT_WORKERS.size());
        assertThat(allowlists).allSatisfy((worker, pattern) -> {
            assertThat(pattern).as("%s %s", worker, ALLOWLIST_VARIABLE).isNotBlank();
            assertThat(FiniteRegex.language(pattern))
                    .as("variables %s admits", worker)
                    .isEqualTo(referenced);
        });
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

    private static Map<String, String> databaseSettings(Map<String, String> config) {
        Map<String, String> result = new TreeMap<>(config);
        result.keySet().removeIf(key -> !key.startsWith("database."));
        return result;
    }

    /** The env ConfigProvider allowlist of the chart and of each compose Connect worker. */
    private static Map<String, String> workerAllowlists() throws IOException {
        ObjectMapper yaml = new ObjectMapper(new YAMLFactory());
        Map<String, String> allowlists = new LinkedHashMap<>();
        JsonNode values = yaml.readTree(ConnectorConfigs.repositoryRoot().resolve(CHART_VALUES).toFile());
        allowlists.put(CHART_VALUES, values.path("kafkaConnect").path("configProviderAllowlistPattern").asText());
        for (Map.Entry<String, String> worker : new TreeMap<>(COMPOSE_CONNECT_WORKERS).entrySet()) {
            JsonNode compose = yaml.readTree(ConnectorConfigs.repositoryRoot().resolve(worker.getKey()).toFile());
            String escaped = compose.path("services").path(worker.getValue())
                    .path("environment").path(ALLOWLIST_VARIABLE).asText();
            // "$$" is Compose escaping for a literal "$".
            allowlists.put(worker.getKey() + " " + worker.getValue(), escaped.replace("$$", "$"));
        }
        return allowlists;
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
