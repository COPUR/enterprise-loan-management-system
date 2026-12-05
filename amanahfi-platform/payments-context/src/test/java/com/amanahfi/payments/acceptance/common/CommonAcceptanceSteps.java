package com.amanahfi.payments.acceptance.common;

import com.amanahfi.payments.acceptance.support.AcceptanceOutcome;
import com.amanahfi.payments.acceptance.support.AcceptanceScenarioContext;
import com.amanahfi.payments.acceptance.support.CbdcAcceptanceContainers;
import com.amanahfi.payments.acceptance.support.ConsentBuilder;
import com.amanahfi.payments.acceptance.support.KafkaCloudEventsSpy;
import com.amanahfi.payments.cbdc.infrastructure.persistence.CbdcMvpEventJpaRepository;
import com.amanahfi.payments.cbdc.infrastructure.persistence.CbdcMvpTransferJpaRepository;
import com.amanahfi.payments.cbdc.infrastructure.persistence.CbdcMvpWalletJpaRepository;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

public class CommonAcceptanceSteps {

    private static final Set<String> REQUIRED_CBDC_V01_PATHS = Set.of(
        "/api/v1/cbdc/digital-dirham/create-wallet",
        "/api/v1/cbdc/digital-dirham/wallet/{walletId}/balance",
        "/api/v1/cbdc/digital-dirham/transfer",
        "/api/v1/cbdc/digital-dirham/transfer/{transferId}/status",
        "/api/v1/cbdc/digital-dirham/wallet/{walletId}/freeze",
        "/api/v1/cbdc/digital-dirham/wallet/{walletId}/events"
    );

    private final AcceptanceScenarioContext context;
    private final CbdcMvpWalletJpaRepository walletJpaRepository;
    private final CbdcMvpTransferJpaRepository transferJpaRepository;
    private final CbdcMvpEventJpaRepository eventJpaRepository;
    private final StringRedisTemplate redisTemplate;
    private final KafkaCloudEventsSpy kafkaSpy;
    private final Clock clock;

    public CommonAcceptanceSteps(
        AcceptanceScenarioContext context,
        CbdcMvpWalletJpaRepository walletJpaRepository,
        CbdcMvpTransferJpaRepository transferJpaRepository,
        CbdcMvpEventJpaRepository eventJpaRepository,
        StringRedisTemplate redisTemplate,
        KafkaCloudEventsSpy kafkaSpy,
        Clock clock
    ) {
        this.context = context;
        this.walletJpaRepository = walletJpaRepository;
        this.transferJpaRepository = transferJpaRepository;
        this.eventJpaRepository = eventJpaRepository;
        this.redisTemplate = redisTemplate;
        this.kafkaSpy = kafkaSpy;
        this.clock = clock;
    }

    @Before
    public void resetScenarioState() {
        context.reset();
        context.recordConsent(ConsentBuilder.aConsent().clock(clock).build());
        eventJpaRepository.deleteAllInBatch();
        transferJpaRepository.deleteAllInBatch();
        walletJpaRepository.deleteAllInBatch();
        try (RedisConnection connection = redisTemplate.getConnectionFactory().getConnection()) {
            connection.serverCommands().flushDb();
        }
        kafkaSpy.startOrReset();
    }

    @Given("the {string} acceptance stack is running")
    @Given("the {string} acceptance stack is running in Testcontainers")
    public void theAcceptanceStackIsRunning(String family) {
        assertThat(family).isEqualToIgnoringCase("CBDC");
        assertThat(CbdcAcceptanceContainers.allRunning()).isTrue();
        try (RedisConnection connection = redisTemplate.getConnectionFactory().getConnection()) {
            assertThat(connection.ping()).isEqualTo("PONG");
        }
    }

    @Given("{role} {string} has passed KYC at tier {string}")
    public void roleHasPassedKycAtTier(String role, String customerId, String tier) {
        context.recordKycTier(customerId, tier);
    }

    @Given("customer {string} passed KYC at tier {string}")
    public void customerPassedKycAtTierLegacy(String customerId, String tier) {
        context.recordKycTier(customerId, tier);
    }

    @Given("customer {string} {authorises} consent {string}")
    public void customerAuthorisesConsent(String customerId, String authorisesVerb, String consentId) {
        context.recordConsent(
            ConsentBuilder.aConsent()
                .clock(clock)
                .consentId(consentId)
                .subjectId(customerId)
                .build()
        );
    }

    @Then("the request is {outcome}")
    public void theRequestIs(AcceptanceOutcome outcome) {
        assertThat(outcome.matches(context.getLastStatusCode()))
            .as("Expected outcome %s (%s) but got HTTP %d body=%s",
                outcome.label(), outcome.httpStatuses(), context.getLastStatusCode(), context.getLastResponseBody())
            .isTrue();
    }

    @Then("the response status is {int}")
    public void theResponseStatusIs(int expectedStatus) {
        assertThat(context.getLastStatusCode()).isEqualTo(expectedStatus);
    }

    @Then("{presence} event {string} is emitted")
    public void presenceEventIsEmitted(String presence, String topic) {
        if ("no".equals(presence)) {
            List<ConsumerRecord<String, String>> records = kafkaSpy.pollUntilCount(topic, 1, Duration.ofMillis(400));
            assertThat(records).isEmpty();
            return;
        }
        List<ConsumerRecord<String, String>> records = kafkaSpy.pollUntilCount(topic, 1, Duration.ofSeconds(10));
        assertThat(records).isNotEmpty();
        kafkaSpy.assertCloudEventsHeadersPresent(records.get(records.size() - 1), true);
    }

    @Then("an event {string} is published with CloudEvents headers")
    public void anEventIsPublishedWithCloudEventsHeaders(String topic) {
        presenceEventIsEmitted("an", topic);
    }

    @Then("no event {string} is published")
    public void noEventIsPublished(String topic) {
        presenceEventIsEmitted("no", topic);
    }

    @Then("exactly one event {string} is emitted for {string}")
    @Then("exactly one event {string} is published for key {string}")
    public void exactlyOneEventIsEmittedFor(String topic, String key) {
        List<ConsumerRecord<String, String>> records = kafkaSpy.pollUntilCount(topic, 1, Duration.ofSeconds(10)).stream()
            .filter(r -> key.equals(r.key()))
            .toList();
        assertThat(records).hasSize(1);
        kafkaSpy.assertCloudEventsHeadersPresent(records.get(0), true);
    }

    @Then("repository {string} publishes an API contract for {string}")
    @SuppressWarnings("unchecked")
    public void repositoryPublishesApiContractFor(String repositoryName, String pathPrefix) throws IOException {
        Path repoRoot = findRepoRoot();
        Path openApiDir = repoRoot.resolve("api/openapi");
        assertThat(openApiDir).isDirectory();
        assertThat(repositoryName).isNotBlank();

        Yaml yaml = new Yaml();
        List<String> matchedPaths = new ArrayList<>();
        try (Stream<Path> files = Files.list(openApiDir)) {
            for (Path specPath : files.filter(p -> p.toString().endsWith(".yaml") || p.toString().endsWith(".yml")).toList()) {
                try (InputStream in = Files.newInputStream(specPath)) {
                    Object parsed = yaml.load(in);
                    if (!(parsed instanceof Map<?, ?> rawSpec)) {
                        continue;
                    }
                    Object openapiVersion = rawSpec.get("openapi");
                    Object pathsObj = rawSpec.get("paths");
                    if (openapiVersion == null || !(pathsObj instanceof Map<?, ?> paths)) {
                        continue;
                    }
                    assertThat(openapiVersion.toString()).startsWith("3.");
                    for (Object rawKey : paths.keySet()) {
                        String path = rawKey.toString();
                        if (path.startsWith(pathPrefix)) {
                            matchedPaths.add(path);
                        }
                    }
                }
            }
        }

        assertThat(matchedPaths)
            .as("Expected OpenAPI paths starting with %s under %s", pathPrefix, openApiDir)
            .containsAll(REQUIRED_CBDC_V01_PATHS);
    }

    private static Path findRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("api/openapi"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate repository root containing api/openapi");
    }
}
