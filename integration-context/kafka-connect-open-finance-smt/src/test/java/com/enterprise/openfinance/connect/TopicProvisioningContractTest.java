package com.enterprise.openfinance.connect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the local topic script and the provider chart's Strimzi topics on the HLD 12.2 catalogue
 * and replication policy: RF 1 with min.insync.replicas 1 locally, RF >= 3 with at least 2 in
 * production, nothing in between (HLD 12.2, 19.1, 19.2; XD-06).
 *
 * <p>The script runs against stub {@code kafka-topics} and {@code kafka-configs} executables that
 * record their arguments, so no broker is needed.</p>
 */
class TopicProvisioningContractTest {

    private static final Path SCRIPT = ConnectorConfigs.repositoryRoot()
            .resolve("infrastructure/kafka-connect/create-open-finance-topics.sh");
    private static final Path CHART_VALUES = ConnectorConfigs.repositoryRoot()
            .resolve("open-finance-context/open-finance-infrastructure/helm/open-finance-provider/values.yaml");
    private static final String PAYMENT_EXECUTION = "openfinance.command.payment-execution.v1";
    private static final String CONSENT_HEARTBEAT = "open-finance-connect-heartbeat.opf-consent";
    private static final String PAYMENT_HEARTBEAT = "open-finance-connect-heartbeat.opf";
    private static final int DEFAULT_PARTITIONS = 12;

    /**
     * HLD 12.2 plus the Debezium heartbeat topics of both connectors (XD-04), which take one
     * partition. A null partition count means the script's OPF_TOPIC_PARTITIONS.
     */
    private static final Map<String, Topic> CATALOGUE = catalogue(
            new Topic("openfinance.provider.payment.v1", "delete", days(7), null),
            new Topic("openfinance.provider.consent.v1", "delete", days(7), null),
            new Topic("openfinance.provider.account-data.v1", "compact", -1, null),
            new Topic(PAYMENT_EXECUTION, "delete", days(7), null),
            new Topic(PAYMENT_EXECUTION + ".retry.1m", "delete", days(1), null),
            new Topic(PAYMENT_EXECUTION + ".retry.15m", "delete", days(2), null),
            new Topic(PAYMENT_EXECUTION + ".retry.2h", "delete", days(7), null),
            new Topic(PAYMENT_EXECUTION + ".dlt", "delete", days(14), null),
            new Topic(PAYMENT_HEARTBEAT, "delete", days(1), 1),
            new Topic(CONSENT_HEARTBEAT, "delete", days(1), 1));
    /** The provider chart carries the payment connector and payment command topics only (XD-04). */
    private static final Set<String> CHART_TOPICS = Set.of(
            "openfinance.provider.payment.v1",
            PAYMENT_EXECUTION,
            PAYMENT_EXECUTION + ".retry.1m",
            PAYMENT_EXECUTION + ".retry.15m",
            PAYMENT_EXECUTION + ".retry.2h",
            PAYMENT_EXECUTION + ".dlt",
            PAYMENT_HEARTBEAT);
    /** Kafka Connect's own storage topics, which the chart provisions for the Connect workers. */
    private static final Set<String> CONNECT_STORAGE_TOPICS = Set.of(
            "open-finance-connect-configs", "open-finance-connect-offsets", "open-finance-connect-status");

    @TempDir
    Path stubs;

    @BeforeEach
    void installStubTools() throws IOException {
        String stub = """
                #!/bin/sh
                {
                  printf '%s' "$(basename "$0")"
                  for argument in "$@"; do
                    printf '\\t%s' "$argument"
                  done
                  printf '\\n'
                } >> "$STUB_LOG"
                """;
        for (String tool : List.of("kafka-topics", "kafka-configs")) {
            Path executable = stubs.resolve(tool);
            Files.writeString(executable, stub);
            Files.setPosixFilePermissions(executable, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }

    @Test
    void scriptDerivesMinInsyncReplicasFromReplicationFactor() throws Exception {
        assertMinInsyncReplicas(Map.of(), "1", "1");
        assertMinInsyncReplicas(Map.of("OPF_TOPIC_REPLICATION_FACTOR", "1"), "1", "1");
        assertMinInsyncReplicas(Map.of("OPF_TOPIC_REPLICATION_FACTOR", "3"), "3", "2");
        assertMinInsyncReplicas(Map.of("OPF_TOPIC_REPLICATION_FACTOR", "5"), "5", "2");
        assertMinInsyncReplicas(Map.of("OPF_TOPIC_REPLICATION_FACTOR", "3", "OPF_TOPIC_MIN_INSYNC_REPLICAS", "3"), "3", "3");
    }

    static Stream<Arguments> undocumentedTopologies() {
        return Stream.of(
                Arguments.of("RF 2", Map.of("OPF_TOPIC_REPLICATION_FACTOR", "2"),
                        "Unsupported replication factor 2: use 1 (local) or >= 3 (production)"),
                Arguments.of("RF 3 with min ISR 1",
                        Map.of("OPF_TOPIC_REPLICATION_FACTOR", "3", "OPF_TOPIC_MIN_INSYNC_REPLICAS", "1"), "min.insync.replicas"),
                Arguments.of("RF 3 with min ISR 4",
                        Map.of("OPF_TOPIC_REPLICATION_FACTOR", "3", "OPF_TOPIC_MIN_INSYNC_REPLICAS", "4"), "min.insync.replicas"),
                Arguments.of("RF 1 with min ISR 2",
                        Map.of("OPF_TOPIC_REPLICATION_FACTOR", "1", "OPF_TOPIC_MIN_INSYNC_REPLICAS", "2"), "min.insync.replicas"),
                Arguments.of("min ISR 0", Map.of("OPF_TOPIC_MIN_INSYNC_REPLICAS", "0"), "OPF_TOPIC_MIN_INSYNC_REPLICAS"),
                Arguments.of("RF 0", Map.of("OPF_TOPIC_REPLICATION_FACTOR", "0"), "OPF_TOPIC_REPLICATION_FACTOR"),
                Arguments.of("non-numeric RF", Map.of("OPF_TOPIC_REPLICATION_FACTOR", "three"), "OPF_TOPIC_REPLICATION_FACTOR"),
                Arguments.of("empty RF", Map.of("OPF_TOPIC_REPLICATION_FACTOR", ""), "OPF_TOPIC_REPLICATION_FACTOR"),
                Arguments.of("empty partitions", Map.of("OPF_TOPIC_PARTITIONS", ""), "OPF_TOPIC_PARTITIONS"),
                Arguments.of("zero partitions", Map.of("OPF_TOPIC_PARTITIONS", "0"), "OPF_TOPIC_PARTITIONS"),
                Arguments.of("negative partitions", Map.of("OPF_TOPIC_PARTITIONS", "-12"), "OPF_TOPIC_PARTITIONS"),
                Arguments.of("non-numeric partitions", Map.of("OPF_TOPIC_PARTITIONS", "12x"), "OPF_TOPIC_PARTITIONS"));
    }

    /** RF 2 is not an approved topology (UAE-C11), and a weakened ISR is rejected before any tool runs. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("undocumentedTopologies")
    void scriptRejectsUndocumentedReplicationTopologies(String topology, Map<String, String> env, String error)
            throws Exception {
        Run run = run(env);

        assertThat(run.exitCode()).as(topology).isNotZero();
        assertThat(run.stderr()).as(topology).contains(error);
        assertThat(run.calls()).as(topology).isEmpty();
    }

    /** Existing topics converge: each create is followed by an alter carrying the same configuration. */
    @Test
    void scriptConvergesExistingTopicConfiguration() throws Exception {
        Run run = run(Map.of("OPF_TOPIC_REPLICATION_FACTOR", "3"));

        assertThat(run.exitCode()).as(run.stderr()).isZero();
        assertThat(run.calls()).hasSize(2 * CATALOGUE.size());
        for (String topic : CATALOGUE.keySet()) {
            List<Call> calls = run.calls().stream().filter(call -> topic.equals(call.topic())).toList();
            assertThat(calls).as(topic).extracting(Call::tool).containsExactly("kafka-topics", "kafka-configs");
            Call create = calls.get(0);
            Call alter = calls.get(1);
            assertThat(create.arguments()).as(topic).contains("--create", "--if-not-exists");
            assertThat(alter.option("--entity-type")).as(topic).isEqualTo("topics");
            assertThat(alter.arguments()).as(topic).contains("--alter");
            assertThat(alter.configs()).as(topic)
                    .containsOnlyKeys("cleanup.policy", "retention.ms", "min.insync.replicas")
                    .isEqualTo(create.configs());
            assertThat(run.calls().indexOf(create)).as(topic).isLessThan(run.calls().indexOf(alter));
        }
    }

    @Test
    void scriptAndChartMatchHldTopicCatalogue() throws Exception {
        Run run = run(Map.of());
        assertThat(run.exitCode()).as(run.stderr()).isZero();
        Map<String, Topic> scripted = run.calls().stream()
                .filter(call -> call.tool().equals("kafka-topics"))
                .map(call -> new Topic(call.topic(), call.configs().get("cleanup.policy"),
                        Long.parseLong(call.configs().get("retention.ms")), Integer.valueOf(call.option("--partitions"))))
                .collect(Collectors.toMap(Topic::name, topic -> topic, (first, second) -> first, LinkedHashMap::new));
        assertThat(scripted).isEqualTo(withDefaultPartitions(CATALOGUE));

        JsonNode strimzi = new ObjectMapper(new YAMLFactory()).readTree(CHART_VALUES.toFile()).path("strimziTopics");
        Map<String, Topic> charted = new LinkedHashMap<>();
        for (JsonNode entry : strimzi.path("topics")) {
            String topicName = entry.path("topicName").asText();
            assertThat(entry.path("name").asText()).as("DNS-1123 KafkaTopic name of %s", topicName)
                    .isEqualTo(topicName.replace('.', '-'));
            if (!CONNECT_STORAGE_TOPICS.contains(topicName)) {
                charted.put(topicName, new Topic(topicName, entry.path("cleanupPolicy").asText(),
                        entry.path("retentionMs").asLong(), entry.path("partitions").asInt()));
            }
        }
        assertThat(charted.keySet()).containsExactlyInAnyOrderElementsOf(CHART_TOPICS);
        charted.forEach((topic, spec) -> assertThat(spec).as(topic).isEqualTo(scripted.get(topic)));

        int replicationFactor = strimzi.path("replicationFactor").asInt();
        int minInsyncReplicas = strimzi.path("minInSyncReplicas").asInt();
        assertThat(replicationFactor).as("production replication factor").isGreaterThanOrEqualTo(3);
        assertThat(minInsyncReplicas).as("production min.insync.replicas").isBetween(2, replicationFactor);
    }

    private void assertMinInsyncReplicas(Map<String, String> env, String replicationFactor, String minInsyncReplicas)
            throws Exception {
        Run run = run(env);

        assertThat(run.exitCode()).as("%s: %s", env, run.stderr()).isZero();
        assertThat(run.calls()).as("%s", env).hasSize(2 * CATALOGUE.size());
        assertThat(run.calls()).as("%s", env).allSatisfy(call ->
                assertThat(call.configs()).containsEntry("min.insync.replicas", minInsyncReplicas));
        assertThat(run.calls().stream().filter(call -> call.tool().equals("kafka-topics")))
                .as("%s", env)
                .allSatisfy(call -> assertThat(call.option("--replication-factor")).isEqualTo(replicationFactor));
    }

    private Run run(Map<String, String> env) throws Exception {
        Path log = stubs.resolve("calls.log");
        Path stderr = stubs.resolve("stderr.log");
        Files.deleteIfExists(log);
        ProcessBuilder builder = new ProcessBuilder("/bin/sh", SCRIPT.toString());
        builder.environment().clear();
        // The stub tools call basename, so the system directories follow the stub directory.
        builder.environment().put("PATH", stubs + ":/usr/bin:/bin");
        builder.environment().put("STUB_LOG", log.toString());
        builder.environment().putAll(env);
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(stderr.toFile());
        Process process = builder.start();
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("script finished").isTrue();
        List<Call> calls = Files.exists(log)
                ? Files.readAllLines(log, StandardCharsets.UTF_8).stream().map(Call::parse).toList()
                : List.of();
        return new Run(process.exitValue(), Files.readString(stderr), calls);
    }

    private static Map<String, Topic> withDefaultPartitions(Map<String, Topic> catalogue) {
        Map<String, Topic> result = new LinkedHashMap<>();
        catalogue.forEach((name, topic) -> result.put(name, new Topic(name, topic.cleanupPolicy(), topic.retentionMs(),
                topic.partitions() == null ? DEFAULT_PARTITIONS : topic.partitions())));
        return result;
    }

    private static Map<String, Topic> catalogue(Topic... topics) {
        Map<String, Topic> result = new LinkedHashMap<>();
        for (Topic topic : topics) {
            result.put(topic.name(), topic);
        }
        return result;
    }

    private static long days(int days) {
        return Duration.ofDays(days).toMillis();
    }

    private record Topic(String name, String cleanupPolicy, long retentionMs, Integer partitions) {
    }

    private record Run(int exitCode, String stderr, List<Call> calls) {
    }

    /** One recorded tool invocation: the tool name and its arguments. */
    private record Call(String tool, List<String> arguments) {

        static Call parse(String line) {
            List<String> fields = Arrays.asList(line.split("\t", -1));
            return new Call(fields.get(0), List.copyOf(fields.subList(1, fields.size())));
        }

        String option(String name) {
            int index = arguments.indexOf(name);
            return index < 0 || index + 1 >= arguments.size() ? null : arguments.get(index + 1);
        }

        String topic() {
            return tool.equals("kafka-configs") ? option("--entity-name") : option("--topic");
        }

        /** The topic configuration: repeated --config for kafka-topics, --add-config for kafka-configs. */
        Map<String, String> configs() {
            Map<String, String> configs = new LinkedHashMap<>();
            for (int index = 0; index + 1 < arguments.size(); index++) {
                String argument = arguments.get(index);
                if (argument.equals("--config") || argument.equals("--add-config")) {
                    for (String entry : arguments.get(index + 1).split(",")) {
                        String[] pair = entry.split("=", 2);
                        configs.put(pair[0], pair.length == 2 ? pair[1] : "");
                    }
                }
            }
            return configs;
        }
    }
}
