package com.enterprise.openfinance.connect.runtime;

import com.enterprise.openfinance.connect.ConnectorConfigs;
import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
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
 * One Kafka Connect worker on the real Connect image, built from this module's Dockerfile and plugin
 * jar, with a KRaft broker and a PostgreSQL database that holds both outbox schemas.
 *
 * <p>The worker mirrors the chart's Connect Deployment: the env ConfigProvider with the chart's
 * allowlist, the client override policy None, and remote JMX on the loopback address
 * ({@code JMXHOST=127.0.0.1}, {@code JMXPORT} = {@code kafkaConnect.jmx.port}), which is the only
 * path the jmx-exporter sidecar reads (HLD 21.1, 21.5). Database TLS is out of scope
 * (sslmode=disable); the unit contract tests pin the TLS settings.</p>
 *
 * <p>The stack needs Docker and fails, never skips, without it.</p>
 */
final class ConnectWorkerStack implements AutoCloseable {

    static final String DATABASE = "openfinance";
    static final String DATABASE_USER = "openfinance";
    /** The chart's {@code kafkaConnect.jmx.port}, served on the loopback address like the pod. */
    static final int JMX_PORT = 9998;
    static final Duration TASK_TIMEOUT = Duration.ofMinutes(3);

    private static final Path MODULE = ConnectorConfigs.repositoryRoot()
            .resolve("integration-context/kafka-connect-open-finance-smt");
    private static final String CHART_VALUES =
            "open-finance-context/open-finance-infrastructure/helm/open-finance-provider/values.yaml";
    /** Both outbox schemas, applied to the one test database in each service's Flyway version order. */
    private static final List<String> MIGRATIONS = List.of(
            "open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance",
            "services/openfinance-consent-authorization-service/src/main/resources/db/migration");
    private static final Pattern MIGRATION_VERSION = Pattern.compile("^V(\\d+)__.+\\.sql$");
    private static final String JMX_URL = "service:jmx:rmi:///jndi/rmi://127.0.0.1:" + JMX_PORT + "/jmxrmi";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private final String salt = "runtime-gate-salt-" + UUID.randomUUID();
    private final String databasePassword = "runtime-gate-db-" + UUID.randomUUID();
    private final Network network;
    private final GenericContainer<?> postgres;
    private final GenericContainer<?> kafka;
    private final GenericContainer<?> connect;

    private ConnectWorkerStack() throws IOException {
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
                        "POSTGRES_PASSWORD", databasePassword))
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
    }

    /**
     * Starts PostgreSQL, the broker and the worker, and stops whatever started when one fails. The
     * test runtime has no SLF4J binding, so a failed start carries the worker's log tail itself.
     */
    static ConnectWorkerStack start() throws IOException {
        ConnectWorkerStack stack = new ConnectWorkerStack();
        try {
            stack.connect.start();
            return stack;
        } catch (RuntimeException exception) {
            exception.addSuppressed(new IllegalStateException("Connect worker log tail:\n" + stack.logTail(60)));
            stack.close();
            throw exception;
        }
    }

    private String logTail(int lines) {
        try {
            List<String> log = connect.getLogs().lines().toList();
            return String.join("\n", log.subList(Math.max(0, log.size() - lines), log.size()));
        } catch (RuntimeException unavailable) {
            return "[no worker log: " + unavailable.getClass().getSimpleName() + "]";
        }
    }

    @Override
    public void close() {
        Stream.of(connect, kafka, postgres).forEach(GenericContainer::stop);
        network.close();
    }

    /** The resolved secrets a log stream, REST response or metric must never carry. */
    Map<String, String> secrets() {
        return Map.of("PII hash salt", salt, "database password", databasePassword);
    }

    HttpResponse<String> putConfig(String name, Map<String, String> config) throws Exception {
        return send(HttpRequest.newBuilder(connectUri("/connectors/" + name + "/config"))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(config))));
    }

    HttpResponse<String> delete(String name) throws Exception {
        return send(HttpRequest.newBuilder(connectUri("/connectors/" + name)).DELETE());
    }

    HttpResponse<String> restartTask(String name, int task) throws Exception {
        return send(HttpRequest.newBuilder(connectUri("/connectors/" + name + "/tasks/" + task + "/restart"))
                .POST(HttpRequest.BodyPublishers.noBody()));
    }

    String get(String path) throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(connectUri(path)).GET());
        assertThat(response.statusCode()).as("GET %s", path).isEqualTo(200);
        return response.body();
    }

    /** Waits until the connector and its single task are RUNNING; fails at once on a FAILED state. */
    void awaitTaskRunning(String name) throws Exception {
        long deadline = System.nanoTime() + TASK_TIMEOUT.toNanos();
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
        fail("Connector %s did not reach RUNNING within %s: %s", name, TASK_TIMEOUT, status);
    }

    /** The status of the connector's single task once it is in {@code state}. */
    JsonNode awaitTaskState(String name, String state) throws Exception {
        long deadline = System.nanoTime() + TASK_TIMEOUT.toNanos();
        String status = "";
        while (System.nanoTime() < deadline) {
            HttpResponse<String> response = send(HttpRequest.newBuilder(connectUri("/connectors/" + name + "/status")).GET());
            status = response.body();
            if (response.statusCode() == 200) {
                JsonNode tasks = JSON.readTree(status).path("tasks");
                if (tasks.size() == 1 && state.equals(tasks.get(0).path("state").asText())) {
                    return tasks.get(0);
                }
            }
            Thread.sleep(1000);
        }
        return fail("Task of %s did not reach %s within %s: %s", name, state, TASK_TIMEOUT, status);
    }

    /** A deleted connector's task releases its replication slot before the next registration reuses it. */
    void awaitSlotReleased(String slot) throws Exception {
        long deadline = System.nanoTime() + TASK_TIMEOUT.toNanos();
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

    /** Runs one statement in the test database, stopping on the first error. */
    void sql(String statement) throws Exception {
        ExecResult result = postgres.execInContainer("psql", "-U", DATABASE_USER, "-d", DATABASE,
                "-v", "ON_ERROR_STOP=1", "-qAt", "-c", statement);
        assertThat(result.getExitCode()).as("psql: %s", result.getStderr()).isZero();
    }

    /**
     * Reads MBean attributes with Kafka's JmxTool over the worker's remote JMX URL, the connection the
     * jmx-exporter sidecar uses. Keys are {@code <ObjectName>:<attribute>} exactly as JMX reports them;
     * an empty map means no registered MBean matches {@code objectNamePattern}.
     */
    Map<String, String> jmx(String objectNamePattern) throws Exception {
        ExecResult result = connect.execInContainer("/kafka/bin/kafka-jmx.sh", "--jmx-url", JMX_URL,
                "--object-name", objectNamePattern, "--one-time", "true", "--report-format", "properties");
        String stdout = result.getStdout();
        // JmxTool reports an empty match on stderr and exits 1.
        if ((stdout + result.getStderr()).contains("No matched attributes for the queried objects")) {
            return Map.of();
        }
        assertThat(result.getExitCode()).as("JmxTool: %s %s", stdout, result.getStderr()).isZero();
        Map<String, String> attributes = new LinkedHashMap<>();
        // properties format: "<ObjectName>:<attribute>=<value>"; values are numbers or strings, the
        // ObjectName may carry '=' and a quoted ':'.
        stdout.lines()
                .filter(line -> line.startsWith(objectNamePattern.substring(0, objectNamePattern.indexOf(':') + 1)))
                .forEach(line -> {
                    int separator = line.lastIndexOf('=');
                    attributes.put(line.substring(0, separator), line.substring(separator + 1));
                });
        return attributes;
    }

    /** Every record on {@code topic} as the console consumer prints it with headers, key and value. */
    List<String> consume(String topic, int expected) throws Exception {
        ExecResult result = kafka.execInContainer("/opt/kafka/bin/kafka-console-consumer.sh",
                "--bootstrap-server", "kafka:9092", "--topic", topic, "--from-beginning",
                "--max-messages", String.valueOf(expected + 1), "--timeout-ms", "15000",
                "--formatter-property", "print.headers=true", "--formatter-property", "print.key=true");
        return result.getStdout().lines().filter(line -> !line.isBlank()).toList();
    }

    String logs() {
        return connect.getLogs();
    }

    String fileLog() throws IOException, InterruptedException {
        ExecResult result = connect.execInContainer("sh", "-c", "cat /kafka/logs/*");
        assertThat(result.getExitCode()).as("cat /kafka/logs/*: %s", result.getStderr()).isZero();
        return result.getStdout();
    }

    private Map<String, String> workerEnvironment() throws IOException {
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
        // The chart's templates/connect-deployment.yaml sets exactly these two variables.
        environment.put("JMXHOST", "127.0.0.1");
        environment.put("JMXPORT", values.path("kafkaConnect").path("jmx").path("port").asText());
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
            environment.put(prefix + "PASSWORD", databasePassword);
            environment.put(prefix + "SSL_MODE", "disable");
            environment.put(prefix + "SSL_ROOT_CERT", databaseCertificates.get(prefix));
        }
        environment.put("OPF_PII_HASH_SALT", salt);
        assertThat(environment.get("JMXPORT")).as("chart kafkaConnect.jmx.port").isEqualTo(String.valueOf(JMX_PORT));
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
                        .sorted(Comparator.comparingInt(ConnectWorkerStack::migrationVersion))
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

    private static HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return HTTP.send(request.timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI connectUri(String path) {
        return URI.create("http://" + connect.getHost() + ":" + connect.getMappedPort(8083) + path);
    }
}
