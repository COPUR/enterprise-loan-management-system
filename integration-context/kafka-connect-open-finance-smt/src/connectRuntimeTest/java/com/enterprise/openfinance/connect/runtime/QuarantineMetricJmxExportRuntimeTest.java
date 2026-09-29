package com.enterprise.openfinance.connect.runtime;

import com.enterprise.openfinance.connect.ConnectorConfigs;
import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Proves on the real Connect image (Debezium 3.6.0.Final, Kafka Connect 4.3.0) that an approved
 * quarantine drop is logged with ids only and counted, and that the count leaves the worker through
 * its remote JMX, the only path the jmx-exporter sidecar reads (XD-07; HLD 11.5, 21.1, 21.3, 21.5).
 *
 * <p>The test walks the observability runbook's "Connector FAILED on SMT Rejection" procedure with
 * the chart's connector definition: a poison row fails the task closed with its
 * {@code [eventId, lsn]} context in the status trace (step 1), one approved entry for that pair is
 * applied through the connector config, as the registration hook does (step 5), the row is dropped
 * before anything is published, and the next valid event is published. JmxTool reads every
 * {@code kafka.connect:type=plugins} MBean at each step.</p>
 *
 * <p>The exported contract, which the canonical Connect JMX rules must match:</p>
 * <ul>
 *   <li>ObjectName {@code kafka.connect:type=plugins,connector=<name>,task=<n>,transformation=contract,contract=<label>}
 *   and attribute {@code quarantined-records-total}. KIP-877 fixes the group and adds the connector,
 *   task and transformation tags; the SMT adds only the contract. JMX quotes a label that contains
 *   {@code :}, so the allow-listed contract appears as {@code contract="openfinance.payment-submitted:1"}.</li>
 *   <li>Every allow-listed contract and {@code unapproved} are registered at zero when the task
 *   starts, so a first drop is an increase from zero.</li>
 *   <li>The MBeans exist only while the task runs: a failed or deleted task unregisters them, and a
 *   restarted task registers them again at zero.</li>
 *   <li>The counter counts drop deliveries. A replay before the source offset is flushed (a task
 *   restart or Debezium's retriable restart) drops and counts the same entry again; the WARN line's
 *   event id, LSN and approval reference identify the entry.</li>
 * </ul>
 *
 * <p>The gate needs Docker and fails, never skips, without it.</p>
 */
class QuarantineMetricJmxExportRuntimeTest {

    private static final String CONNECTOR = "open-finance-outbox-postgres";
    private static final String PROVIDER_TOPIC = "openfinance.provider.payment.v1";
    private static final String CONTRACT = "openfinance.payment-submitted:1";
    private static final String PLUGIN_MBEANS = "kafka.connect:type=plugins,*";
    private static final String COUNTER = "quarantined-records-total";
    private static final String APPROVED_BEAN = "kafka.connect:type=plugins,connector=" + CONNECTOR
            + ",task=0,transformation=contract,contract=\"" + CONTRACT + "\":" + COUNTER;
    private static final String UNAPPROVED_BEAN = "kafka.connect:type=plugins,connector=" + CONNECTOR
            + ",task=0,transformation=contract,contract=unapproved:" + COUNTER;
    private static final String POISON_ID = "7c9e6679-7425-40de-944b-e07fc1f90ae7";
    private static final String VALID_ID = "9b2e4f1a-3c5d-4e6f-8a7b-0c1d2e3f4a5b";
    private static final String APPROVAL = "CHG-RD04-0001";
    private static final String TASK_START_LOG = "Starting PostgresConnectorTask with configuration:";
    private static final String DROP_LOG = "Open Finance outbox event quarantined by approved policy: ";
    private static final Pattern TRIAGE_CONTEXT = Pattern.compile("\\[eventId=([0-9a-f-]{36}), lsn=([1-9][0-9]*)]");
    private static final ObjectMapper JSON = new ObjectMapper();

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

    @Test
    void approvedQuarantineDropIsLoggedWithIdsOnlyAndCountedOverRemoteJmx() throws Exception {
        Map<String, String> config = Definition.PAYMENT_HELM.load();
        HttpResponse<String> registration = stack.putConfig(CONNECTOR, config);
        assertThat(registration.statusCode()).as("PUT %s: %s", CONNECTOR, registration.body()).isIn(200, 201);
        try {
            stack.awaitTaskRunning(CONNECTOR);
            assertThat(stack.jmx(PLUGIN_MBEANS))
                    .as("plugin MBeans of the running task, registered at zero")
                    .containsExactlyInAnyOrderEntriesOf(Map.of(APPROVED_BEAN, "0.0", UNAPPROVED_BEAN, "0.0"));

            stack.sql(insert(POISON_ID, poisonPayload()));
            JsonNode failed = stack.awaitTaskState(CONNECTOR, "FAILED");
            Matcher context = TRIAGE_CONTEXT.matcher(failed.path("trace").asText());
            assertThat(context.find()).as("[eventId, lsn] triage context in the task trace").isTrue();
            assertThat(context.group(1)).isEqualTo(POISON_ID);
            String lsn = context.group(2);
            assertThat(stack.jmx(PLUGIN_MBEANS)).as("plugin MBeans of the failed task").isEmpty();

            Map<String, String> quarantined = new HashMap<>(config);
            quarantined.put("transforms.contract.quarantine.entries", POISON_ID + "|" + lsn + "|" + APPROVAL);
            HttpResponse<String> update = stack.putConfig(CONNECTOR, quarantined);
            assertThat(update.statusCode()).as("PUT %s: %s", CONNECTOR, update.body()).isEqualTo(200);
            awaitRunningAfterReconfiguration();

            List<String> drops = awaitDropsCounted();
            assertThat(drops).allSatisfy(line -> assertThat(line.substring(line.indexOf(DROP_LOG) + DROP_LOG.length()))
                    .as("ids-only drop log")
                    .startsWith("eventId=" + POISON_ID + ", lsn=" + lsn + ", contract=" + CONTRACT
                            + ", approval=" + APPROVAL + " ")
                    .doesNotContain("AE000000000000000000001", "AE000000000000000000002", "PAY-9F2C4D7E",
                            "CONSENT-3B6E1A2C", "123456789012345.6789", "requestedExecutionDate"));
            assertThat(stack.jmx(PLUGIN_MBEANS)).as("plugin MBeans after the drop")
                    .containsEntry(UNAPPROVED_BEAN, "0.0")
                    .containsOnlyKeys(APPROVED_BEAN, UNAPPROVED_BEAN);

            stack.sql(insert(VALID_ID, validPayload()));
            List<String> published = awaitPublished();
            assertThat(published).as("records on %s", PROVIDER_TOPIC).hasSize(1);
            assertThat(published.getFirst()).contains(VALID_ID).doesNotContain(POISON_ID);
        } finally {
            HttpResponse<String> deletion = stack.delete(CONNECTOR);
            assertThat(deletion.statusCode()).as("DELETE %s", CONNECTOR).isIn(200, 204);
            stack.awaitSlotReleased(config.get("slot.name"));
        }
        assertThat(stack.jmx(PLUGIN_MBEANS)).as("plugin MBeans after the connector is deleted").isEmpty();
    }

    /**
     * A config update restarts the task. Runbook step 5: restart the task once if it is still FAILED,
     * because the worker may report the stale state until the new task starts.
     */
    private static void awaitRunningAfterReconfiguration() throws Exception {
        long restartAt = System.nanoTime() + 60_000_000_000L;
        long deadline = System.nanoTime() + ConnectWorkerStack.TASK_TIMEOUT.toNanos();
        boolean restarted = false;
        String state = "";
        while (System.nanoTime() < deadline) {
            JsonNode tasks = JSON.readTree(stack.get("/connectors/" + CONNECTOR + "/status")).path("tasks");
            state = tasks.size() == 1 ? tasks.get(0).path("state").asText() : "tasks=" + tasks.size();
            if ("RUNNING".equals(state)) {
                return;
            }
            if (!restarted && "FAILED".equals(state) && System.nanoTime() > restartAt) {
                assertThat(stack.restartTask(CONNECTOR, 0).statusCode()).as("task restart").isIn(200, 202, 204);
                restarted = true;
            }
            Thread.sleep(1000);
        }
        fail("Task of %s did not return to RUNNING after the quarantine entry: %s", CONNECTOR, state);
    }

    /**
     * Waits until the running task has dropped the row and its counter equals the drop lines it
     * logged since it started: every drop is logged and counted, one to one.
     */
    private static List<String> awaitDropsCounted() throws Exception {
        long deadline = System.nanoTime() + ConnectWorkerStack.TASK_TIMEOUT.toNanos();
        List<String> drops = List.of();
        String counted = null;
        while (System.nanoTime() < deadline) {
            counted = stack.jmx(PLUGIN_MBEANS).get(APPROVED_BEAN);
            String log = stack.logs();
            drops = log.substring(Math.max(0, log.lastIndexOf(TASK_START_LOG))).lines()
                    .filter(line -> line.contains(DROP_LOG))
                    .toList();
            if (!drops.isEmpty() && counted != null && Double.parseDouble(counted) == drops.size()) {
                return drops;
            }
            Thread.sleep(1000);
        }
        return fail("Approved drop not counted: %s=%s, drop lines since the task started=%s", COUNTER, counted, drops);
    }

    private static List<String> awaitPublished() throws Exception {
        List<String> published = List.of();
        for (int attempt = 0; attempt < 6 && published.isEmpty(); attempt++) {
            published = stack.consume(PROVIDER_TOPIC, 1).stream()
                    .filter(line -> line.contains(VALID_ID) || line.contains(POISON_ID))
                    .toList();
        }
        return published;
    }

    /** The canonical outbox candidate, which the contract and privacy SMTs publish. */
    private static ObjectNode validPayload() throws Exception {
        return (ObjectNode) JSON.readTree(Files.readString(ConnectorConfigs.repositoryRoot()
                .resolve("contracts/events/open-finance/examples/payment-submitted-v1.outbox-candidate.json")));
    }

    /** Jackson 2's default temporal rendering passes the contract SMT and fails the privacy schema. */
    private static ObjectNode poisonPayload() throws Exception {
        ObjectNode payload = validPayload();
        payload.putArray("requestedExecutionDate").add(2026).add(8).add(4);
        return payload;
    }

    private static String insert(String eventId, ObjectNode payload) throws Exception {
        return """
                INSERT INTO open_finance.event_outbox (id, idempotency_key, aggregate_type, aggregate_id,
                    event_type, contract_name, contract_version, payload, tenant_id, correlation_id,
                    data_classification, occurred_at)
                VALUES ('%s', '%s', 'payment', 'PAY-9F2C4D7E', 'PaymentSubmitted',
                    'openfinance.payment-submitted', '1', $payload$%s$payload$::jsonb, 'TENANT-0001',
                    'CORR-5E8A1F3B', 'CONFIDENTIAL', '2026-08-03T03:00:00.123456Z')
                """.formatted(eventId, eventId, JSON.writeValueAsString(payload));
    }
}
