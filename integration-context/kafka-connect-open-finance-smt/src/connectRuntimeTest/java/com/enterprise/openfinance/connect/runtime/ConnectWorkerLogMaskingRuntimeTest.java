package com.enterprise.openfinance.connect.runtime;

import com.enterprise.openfinance.connect.ConnectorConfigs;
import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Registers each committed Open Finance connector definition on the real Connect image and proves
 * that no secret the worker resolves through its env ConfigProvider reaches a log stream.
 *
 * <p>Kafka Connect resolves {@code ${env:...}} before a task starts, and Debezium logs every task
 * setting at INFO. The gate scans both streams a deployment ships: the container's stdout and stderr,
 * which the platform collector forwards (locally Alloy to Loki), and the Debezium file appender under
 * {@code /kafka/logs}. The image is built from this module's Dockerfile and plugin jar. The worker
 * mirrors the chart's Connect deployment: the env ConfigProvider with the chart's allowlist and the
 * client override policy None. Database TLS is out of scope here (sslmode=disable); the unit contract
 * tests pin the TLS settings. HLD 11.3, 11.5 and 18.3; UAE-C10.</p>
 *
 * <p>The gate needs Docker and fails, never skips, without it.</p>
 */
class ConnectWorkerLogMaskingRuntimeTest {

    private static final String SALT = "runtime-gate-salt-" + UUID.randomUUID();
    private static final String DATABASE_PASSWORD = "runtime-gate-db-" + UUID.randomUUID();
    private static final String DATABASE = "openfinance";
    private static final String DATABASE_USER = "openfinance";
    private static final Map<String, String> SECRETS = Map.of(
            "PII hash salt", SALT,
            "database password", DATABASE_PASSWORD);
    private static final String TASK_CONFIGURATION_LOG = "Starting PostgresConnectorTask with configuration:";
    private static final String SALT_SETTING = "transforms.privacy.hash.salt";
    private static final String MASK = "********";
    private static final Path MODULE = ConnectorConfigs.repositoryRoot()
            .resolve("integration-context/kafka-connect-open-finance-smt");
    private static final String CHART_VALUES =
            "open-finance-context/open-finance-infrastructure/helm/open-finance-provider/values.yaml";
    /** Both outbox schemas, applied to the one test database in each service's Flyway version order. */
    private static final List<String> MIGRATIONS = List.of(
            "open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance",
            "services/openfinance-consent-authorization-service/src/main/resources/db/migration");
    private static final Pattern MIGRATION_VERSION = Pattern.compile("^V(\\d+)__.+\\.sql$");
    /** The names the local registration script, the deployment guide 13.1 and the chart use. */
    private static final Map<Definition, String> CONNECTOR_NAMES = Map.of(
            Definition.PAYMENT_LOCAL, "open-finance-outbox",
            Definition.CONSENT, "openfinance-consent-outbox-postgres",
            Definition.PAYMENT_HELM, "open-finance-outbox-postgres");
    private static final Duration TASK_START_TIMEOUT = Duration.ofMinutes(3);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private static Network network;
    private static GenericContainer<?> postgres;
    private static GenericContainer<?> kafka;
    private static GenericContainer<?> connect;

    @BeforeAll
    static void startConnectWorker() throws IOException {
        Map<String, String> workerEnvironment = workerEnvironment();
        for (Definition definition : Definition.values()) {
            assertThat(workerEnvironment)
                    .as("worker variables for %s", definition.name())
                    .containsKeys(ConnectorConfigs.environmentReferences(definition.load()).toArray(String[]::new));
        }

        network = Network.newNetwork();
        postgres = new GenericContainer<>(DockerImageName.parse("postgres:17-alpine"))
                .withNetwork(network)
                .withNetworkAliases("opf-postgres")
                .withEnv(Map.of(
                        "POSTGRES_DB", DATABASE,
                        "POSTGRES_USER", DATABASE_USER,
                        "POSTGRES_PASSWORD", DATABASE_PASSWORD))
                .withCommand("postgres", "-c", "wal_level=logical",
                        "-c", "max_replication_slots=8", "-c", "max_wal_senders=8")
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2)
                        .withStartupTimeout(Duration.ofMinutes(2)));
        int order = 0;
        for (Path migration : migrations()) {
            postgres.withCopyFileToContainer(MountableFile.forHostPath(migration),
                    "/docker-entrypoint-initdb.d/%02d-%s".formatted(++order, migration.getFileName()));
        }
        kafka = new GenericContainer<>(DockerImageName.parse("apache/kafka:4.3.1"))
                .withNetwork(network)
                .withNetworkAliases("kafka")
                .withCreateContainerCmdModifier(command -> command.withHostName("kafka"))
                .withEnv(Map.ofEntries(
                        Map.entry("KAFKA_NODE_ID", "1"),
                        Map.entry("KAFKA_PROCESS_ROLES", "broker,controller"),
                        Map.entry("KAFKA_LISTENERS", "PLAINTEXT://:9092,CONTROLLER://:9093"),
                        Map.entry("KAFKA_ADVERTISED_LISTENERS", "PLAINTEXT://kafka:9092"),
                        Map.entry("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP", "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT"),
                        Map.entry("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER"),
                        Map.entry("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@kafka:9093"),
                        Map.entry("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1"),
                        Map.entry("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1"),
                        Map.entry("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1"),
                        Map.entry("KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS", "0")))
                .waitingFor(Wait.forLogMessage(".*Kafka Server started.*", 1)
                        .withStartupTimeout(Duration.ofMinutes(2)));
        connect = new GenericContainer<>(connectImage())
                .withNetwork(network)
                .withEnv(workerEnvironment)
                .withExposedPorts(8083)
                .dependsOn(postgres, kafka)
                .waitingFor(Wait.forHttp("/connectors").forPort(8083).forStatusCode(200)
                        .withStartupTimeout(Duration.ofMinutes(4)));
        connect.start();
    }

    @AfterAll
    static void stopConnectWorker() {
        Stream.of(connect, kafka, postgres).filter(container -> container != null).forEach(GenericContainer::stop);
        if (network != null) {
            network.close();
        }
    }

    @ParameterizedTest
    @EnumSource(Definition.class)
    void noResolvedSecretReachesTheWorkerLogs(Definition definition) throws Exception {
        String name = CONNECTOR_NAMES.get(definition);
        Map<String, String> config = definition.load();
        int taskStartsBefore = occurrences(connect.getLogs(), TASK_CONFIGURATION_LOG);

        HttpResponse<String> registration = send(HttpRequest.newBuilder(connectUri("/connectors/" + name + "/config"))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(config))));
        assertThat(registration.statusCode()).as("PUT %s: %s", name, registration.body()).isIn(200, 201);
        try {
            awaitTaskRunning(name);
            String containerLog = connect.getLogs();
            Map<String, String> logStreams = new LinkedHashMap<>();
            logStreams.put("container stdout/stderr", containerLog);
            logStreams.put("/kafka/logs", fileLog());

            logStreams.forEach((stream, log) -> {
                SECRETS.forEach((secret, value) -> assertThat(linesContaining(log, value))
                        .as("%s lines carrying the %s after registering %s", stream, secret, name)
                        .isEmpty());
                // The scan is not vacuous: the stream holds Debezium's task configuration log, with
                // the salt setting masked.
                assertThat(linesContaining(log, TASK_CONFIGURATION_LOG))
                        .as("%s task configuration logs", stream)
                        .isNotEmpty();
                assertThat(linesContaining(log, SALT_SETTING + " = " + MASK))
                        .as("%s masked %s settings", stream, SALT_SETTING)
                        .isNotEmpty();
            });
            assertThat(occurrences(containerLog, TASK_CONFIGURATION_LOG))
                    .as("task configuration logs after registering %s", name)
                    .isGreaterThan(taskStartsBefore);
            String rest = get("/connectors/" + name + "/config") + get("/connectors/" + name + "/tasks");
            SECRETS.forEach((secret, value) -> assertThat(rest.contains(value))
                    .as("Connect REST config or task config of %s carries the %s", name, secret)
                    .isFalse());
        } finally {
            HttpResponse<String> deletion = send(HttpRequest.newBuilder(connectUri("/connectors/" + name)).DELETE());
            assertThat(deletion.statusCode()).as("DELETE %s", name).isIn(200, 204);
            awaitSlotReleased(config.get("slot.name"));
        }
    }

    private static Map<String, String> workerEnvironment() throws IOException {
        JsonNode values = new ObjectMapper(new YAMLFactory())
                .readTree(ConnectorConfigs.repositoryRoot().resolve(CHART_VALUES).toFile());
        Map<String, String> environment = new LinkedHashMap<>();
        environment.put("BOOTSTRAP_SERVERS", "kafka:9092");
        environment.put("GROUP_ID", "opf-runtime-gate");
        environment.put("CONFIG_STORAGE_TOPIC", "opf-runtime-gate-configs");
        environment.put("OFFSET_STORAGE_TOPIC", "opf-runtime-gate-offsets");
        environment.put("STATUS_STORAGE_TOPIC", "opf-runtime-gate-status");
        environment.put("CONFIG_STORAGE_REPLICATION_FACTOR", "1");
        environment.put("OFFSET_STORAGE_REPLICATION_FACTOR", "1");
        environment.put("STATUS_STORAGE_REPLICATION_FACTOR", "1");
        environment.put("CONNECT_CONNECTOR_CLIENT_CONFIG_OVERRIDE_POLICY", "None");
        environment.put("CONNECT_CONFIG_PROVIDERS", "env");
        environment.put("CONNECT_CONFIG_PROVIDERS_ENV_CLASS",
                "org.apache.kafka.common.config.provider.EnvVarConfigProvider");
        environment.put("CONNECT_CONFIG_PROVIDERS_ENV_PARAM_ALLOWLIST_PATTERN",
                values.path("kafkaConnect").path("configProviderAllowlistPattern").asText());
        environment.put("KAFKA_CONNECT_PLUGINS_DIR", "/kafka/connect,/kafka/connect/openfinance");
        // Both connectors capture the same test database. The payment CA path is the chart's mount;
        // the chart does not mount a consent CA yet (deployment guide 13.1), so its path is a stand-in.
        Map<String, String> databaseCertificates = Map.of(
                "OPF_DB_", "/etc/open-finance/database-tls/ca.crt",
                "OPF_CONSENT_DB_", "/etc/open-finance/consent-database-tls/ca.crt");
        for (String prefix : List.of("OPF_DB_", "OPF_CONSENT_DB_")) {
            environment.put(prefix + "HOST", "opf-postgres");
            environment.put(prefix + "PORT", "5432");
            environment.put(prefix + "NAME", DATABASE);
            environment.put(prefix + "USER", DATABASE_USER);
            environment.put(prefix + "PASSWORD", DATABASE_PASSWORD);
            environment.put(prefix + "SSL_MODE", "disable");
            environment.put(prefix + "SSL_ROOT_CERT", databaseCertificates.get(prefix));
        }
        environment.put("OPF_PII_HASH_SALT", SALT);
        return environment;
    }

    /** This module's Dockerfile with the single plugin jar its COPY instruction picks up. */
    private static ImageFromDockerfile connectImage() throws IOException {
        List<Path> jars;
        try (Stream<Path> libs = Files.list(MODULE.resolve("build/libs"))) {
            jars = libs.filter(path -> path.getFileName().toString().matches("kafka-connect-open-finance-smt-.*\\.jar"))
                    .toList();
        }
        assertThat(jars).as("plugin jars in build/libs").hasSize(1);
        return new ImageFromDockerfile()
                .withFileFromPath("Dockerfile", MODULE.resolve("Dockerfile"))
                .withFileFromPath("build/libs/" + jars.getFirst().getFileName(), jars.getFirst());
    }

    private static List<Path> migrations() throws IOException {
        List<Path> ordered = new ArrayList<>();
        for (String directory : MIGRATIONS) {
            try (Stream<Path> files = Files.list(ConnectorConfigs.repositoryRoot().resolve(directory))) {
                files.filter(path -> MIGRATION_VERSION.matcher(path.getFileName().toString()).matches())
                        .sorted(Comparator.comparingInt(ConnectWorkerLogMaskingRuntimeTest::migrationVersion))
                        .forEach(ordered::add);
            }
        }
        return ordered;
    }

    private static int migrationVersion(Path migration) {
        Matcher matcher = MIGRATION_VERSION.matcher(migration.getFileName().toString());
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Not a versioned migration: " + migration);
        }
        return Integer.parseInt(matcher.group(1));
    }

    private static void awaitTaskRunning(String name) throws Exception {
        long deadline = System.nanoTime() + TASK_START_TIMEOUT.toNanos();
        String status = "";
        while (System.nanoTime() < deadline) {
            HttpResponse<String> response = send(HttpRequest.newBuilder(connectUri("/connectors/" + name + "/status")).GET());
            status = response.body();
            if (response.statusCode() == 200) {
                JsonNode node = JSON.readTree(status);
                JsonNode tasks = node.path("tasks");
                if (tasks.findValuesAsText("state").contains("FAILED")
                        || "FAILED".equals(node.path("connector").path("state").asText())) {
                    fail("Connector %s failed: %s", name, status);
                }
                if ("RUNNING".equals(node.path("connector").path("state").asText())
                        && tasks.size() == 1
                        && "RUNNING".equals(tasks.get(0).path("state").asText())) {
                    return;
                }
            }
            Thread.sleep(1000);
        }
        fail("Connector %s did not reach RUNNING within %s: %s", name, TASK_START_TIMEOUT, status);
    }

    /** A deleted connector's task releases its replication slot before the next registration reuses it. */
    private static void awaitSlotReleased(String slot) throws Exception {
        long deadline = System.nanoTime() + TASK_START_TIMEOUT.toNanos();
        String active = "";
        while (System.nanoTime() < deadline) {
            ExecResult result = postgres.execInContainer("psql", "-U", DATABASE_USER, "-d", DATABASE, "-tAc",
                    "SELECT active FROM pg_replication_slots WHERE slot_name = '" + slot + "'");
            active = result.getStdout().trim();
            if (result.getExitCode() == 0 && active.equals("f")) {
                return;
            }
            Thread.sleep(500);
        }
        fail("Replication slot %s was not released: active=%s", slot, active);
    }

    private static String fileLog() throws IOException, InterruptedException {
        ExecResult result = connect.execInContainer("sh", "-c", "cat /kafka/logs/*");
        assertThat(result.getExitCode()).as("cat /kafka/logs/*: %s", result.getStderr()).isZero();
        return result.getStdout();
    }

    private static String get(String path) throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(connectUri(path)).GET());
        assertThat(response.statusCode()).as("GET %s", path).isEqualTo(200);
        return response.body();
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return HTTP.send(request.timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static URI connectUri(String path) {
        return URI.create("http://" + connect.getHost() + ":" + connect.getMappedPort(8083) + path);
    }

    private static int occurrences(String text, String needle) {
        int count = 0;
        for (int index = text.indexOf(needle); index >= 0; index = text.indexOf(needle, index + needle.length())) {
            count++;
        }
        return count;
    }

    private static List<String> linesContaining(String text, String needle) {
        return text.lines().filter(line -> line.contains(needle)).toList();
    }
}
