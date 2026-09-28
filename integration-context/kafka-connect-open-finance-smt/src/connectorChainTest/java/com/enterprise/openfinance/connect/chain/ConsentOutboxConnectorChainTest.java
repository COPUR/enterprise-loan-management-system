package com.enterprise.openfinance.connect.chain;

import com.enterprise.openfinance.connect.ConnectorConfigs.Definition;
import com.enterprise.openfinance.connect.chain.ConnectorChain.WireRecord;
import com.enterprise.openfinance.connect.chain.DebeziumRecords.OutboxRow;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.connect.source.SourceRecord;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static com.enterprise.openfinance.connect.chain.ChainFixtures.example;
import static com.enterprise.openfinance.connect.chain.ChainFixtures.object;
import static com.enterprise.openfinance.connect.chain.ChainFixtures.resolvedConfig;
import static com.enterprise.openfinance.connect.chain.DebeziumRecords.CONSENT_OUTBOX;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wire-level proof for the consent outbox connector: the customer identifier is renamed and
 * replaced by a salted hash and the free-text revocation reason is masked before serialization.
 */
class ConsentOutboxConnectorChainTest {

    private static final String PROVIDER_TOPIC = "openfinance.provider.consent.v1";
    private static final String EVENT_ID = "5b0c9a3e-2f6d-4c1a-9e7b-3d8f1a2b4c6e";
    private static final long LSN = 31_450_112L;
    /** sha256(HASH_SALT || 0x00 || "CUST-000001"), computed independently of the SMT. */
    private static final String EXPECTED_CUSTOMER_REFERENCE =
            "sha256:aebfc1a38d172dc98428b67acffe5a2dfc04fd890697df71b1e37e4b1a88dfc6";
    private static final OutboxRow CONSENT_ROW = new OutboxRow(
            EVENT_ID,
            EVENT_ID,
            "consent",
            "CONSENT-7D4A2E91",
            "ConsentRevoked",
            "openfinance.consent-lifecycle",
            "1",
            example("consent-lifecycle-v1.outbox-candidate.json"),
            "TENANT-0001",
            "CORR-9A4C2E7F",
            null,
            null,
            "RESTRICTED",
            "2026-08-03T03:00:00.123456Z"
    );

    @Test
    void heartbeatRecordsBypassPrivacy() throws Exception {
        Map<String, String> config = resolvedConfig(Definition.CONSENT);
        String heartbeatTopic = DebeziumRecords.heartbeatTopic(config);
        SourceRecord heartbeat = DebeziumRecords.heartbeat(heartbeatTopic, config.get("topic.prefix"), LSN);

        try (ConnectorChain chain = ConnectorChain.of(config)) {
            assertThat(chain.transform(heartbeat)).as("no transform touches a heartbeat").isSameAs(heartbeat);
            WireRecord wire = chain.publish(heartbeat);

            assertThat(wire).isNotNull();
            assertThat(wire.topic()).isEqualTo("open-finance-connect-heartbeat.opf-consent");
        }
    }

    @Test
    void realisticConsentCandidatePublishesHashedCustomerReference() throws Exception {
        try (ConnectorChain chain = ConnectorChain.of(resolvedConfig(Definition.CONSENT))) {
            WireRecord wire = chain.publish(DebeziumRecords.insert(CONSENT_OUTBOX, CONSENT_ROW, LSN));

            assertThat(wire).as("published record").isNotNull();
            assertThat(wire.topic()).isEqualTo(PROVIDER_TOPIC);
            assertThat(wire.key()).as("key bytes: raw UTF-8 consent id without JSON quoting")
                    .isEqualTo("CONSENT-7D4A2E91".getBytes(StandardCharsets.UTF_8));
            assertThat(wire.valueText()).doesNotContain("CUST-000001", "customer request", "customerId");

            ObjectNode published = object(wire.valueText());
            assertThat(published.path("customerReference").asText())
                    .matches("sha256:[0-9a-f]{64}")
                    .isEqualTo(EXPECTED_CUSTOMER_REFERENCE);
            assertThat(published.has("customerId")).as("internal customerId").isFalse();
            assertThat(published.path("revocationReason").asText()).isEqualTo("[REDACTED]");

            ObjectNode expectedUnchanged = object(example("consent-lifecycle-v1.outbox-candidate.json"));
            expectedUnchanged.remove("customerId");
            expectedUnchanged.remove("revocationReason");
            ObjectNode publishedUnchanged = published.deepCopy();
            publishedUnchanged.remove("customerReference");
            publishedUnchanged.remove("revocationReason");
            assertThat(publishedUnchanged).isEqualTo(expectedUnchanged);

            assertThat(wire.header("id")).isEqualTo(EVENT_ID);
            assertThat(wire.header("contractName")).isEqualTo("openfinance.consent-lifecycle");
            assertThat(wire.header("contractVersion")).isEqualTo("1");
            assertThat(wire.header("dataClassification")).isEqualTo("RESTRICTED");
        }
    }
}
