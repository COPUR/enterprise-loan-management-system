package com.enterprise.openfinance.connect.runtime;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Registers each committed Open Finance connector definition on the real Connect image and proves
 * that no secret the worker resolves through its env ConfigProvider reaches a log stream.
 *
 * <p>Kafka Connect resolves {@code ${env:...}} before a task starts, and Debezium logs every task
 * setting at INFO. The gate scans both streams a deployment ships: the container's stdout and stderr,
 * which the platform collector forwards (locally Alloy to Loki), and the Debezium file appender under
 * {@code /kafka/logs}. The worker is {@link ConnectWorkerStack}, which mirrors the chart's Connect
 * deployment. HLD 11.3, 11.5 and 18.3; UAE-C10.</p>
 *
 * <p>The gate needs Docker and fails, never skips, without it.</p>
 */
class ConnectWorkerLogMaskingRuntimeTest {

    private static final String TASK_CONFIGURATION_LOG = "Starting PostgresConnectorTask with configuration:";
    private static final String SALT_SETTING = "transforms.privacy.hash.salt";
    private static final String MASK = "********";
    /** The names the local registration script, the deployment guide 13.1 and the chart use. */
    private static final Map<Definition, String> CONNECTOR_NAMES = Map.of(
            Definition.PAYMENT_LOCAL, "open-finance-outbox",
            Definition.CONSENT, "openfinance-consent-outbox-postgres",
            Definition.PAYMENT_HELM, "open-finance-outbox-postgres");

    private static ConnectWorkerStack stack;

    @BeforeAll
    static void startConnectWorker() throws Exception {
        stack = ConnectWorkerStack.start();
    }

    @AfterAll
    static void stopConnectWorker() {
        if (stack != null) {
            stack.close();
        }
    }

    @ParameterizedTest
    @EnumSource(Definition.class)
    void noResolvedSecretReachesTheWorkerLogs(Definition definition) throws Exception {
        String name = CONNECTOR_NAMES.get(definition);
        Map<String, String> config = definition.load();
        Map<String, String> secrets = stack.secrets();
        int taskStartsBefore = occurrences(stack.logs(), TASK_CONFIGURATION_LOG);

        HttpResponse<String> registration = stack.putConfig(name, config);
        assertThat(registration.statusCode()).as("PUT %s: %s", name, registration.body()).isIn(200, 201);
        try {
            stack.awaitTaskRunning(name);
            String containerLog = stack.logs();
            Map<String, String> logStreams = new LinkedHashMap<>();
            logStreams.put("container stdout/stderr", containerLog);
            logStreams.put("/kafka/logs", stack.fileLog());

            logStreams.forEach((stream, log) -> {
                secrets.forEach((secret, value) -> assertThat(linesContaining(log, value))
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
            String rest = stack.get("/connectors/" + name + "/config") + stack.get("/connectors/" + name + "/tasks");
            secrets.forEach((secret, value) -> assertThat(rest.contains(value))
                    .as("Connect REST config or task config of %s carries the %s", name, secret)
                    .isFalse());
        } finally {
            HttpResponse<String> deletion = stack.delete(name);
            assertThat(deletion.statusCode()).as("DELETE %s", name).isIn(200, 204);
            stack.awaitSlotReleased(config.get("slot.name"));
        }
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
